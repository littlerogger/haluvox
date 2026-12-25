package com.littlerogger.haluvox.data

import android.app.PendingIntent
import android.app.job.JobInfo
import android.app.job.JobParameters
import android.app.job.JobScheduler
import android.app.job.JobService
import android.content.BroadcastReceiver
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.pm.PackageInstaller
import android.net.Uri
import android.os.Build
import android.provider.Settings
import android.util.Log
import androidx.core.content.IntentCompat
import androidx.core.content.edit
import androidx.core.content.pm.PackageInfoCompat
import com.littlerogger.haluvox.BuildConfig
import com.littlerogger.haluvox.Haluvox
import java.io.File
import java.io.IOException
import java.net.HttpURLConnection
import java.net.URL
import java.security.MessageDigest
import java.util.concurrent.TimeUnit
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/**
 * Atualização pelo próprio app: pergunta ao GitHub qual é a versão mais nova, baixa o APK e o entrega ao Android.
 * O arquivo só é aceito se tiver o resumo SHA-256 publicado; e o Android só o instala se a assinatura for a mesma.
 */
class Updates(private val app: Haluvox) {
    val supported get() = true
    /** Só do Android 12 em diante um app pode se atualizar sem perguntar. */
    val canBeAutomatic get() = Build.VERSION.SDK_INT >= 31

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private val prefs = app.getSharedPreferences("updates", Context.MODE_PRIVATE)
    private val folder = File(app.cacheDir, "update")
    private val installed = app.packageManager.getPackageInfo(app.packageName, 0)
    private val current = installed.versionName.orEmpty()
    private var release: Release? = null
    private var checking: Job? = null
    private var installing: Job? = null

    private val ui = MutableStateFlow(UpdateState(checkedAt = prefs.getLong("checked", 0), automatic = prefs.getBoolean("automatic", true)))
    val state: StateFlow<UpdateState> = ui

    init { known(prefs.getString("release", null)) }

    private fun known(json: String?) {
        release = json?.let { Release.parse(it, Build.SUPPORTED_ABIS.toList()) }?.takeIf { Release.newer(it.version, current) }
        ui.update { it.copy(version = release?.version, notes = release?.notes.orEmpty()) }
    }

    /** O app apareceu na tela: conta que mudou de versão, se for o caso, e procura outra de tempos em tempos. */
    fun opened() {
        val before = prefs.getString("version", null)
        if (before != current) {
            prefs.edit { putString("version", current) }
            if (before != null) app.say("Haluvox atualizado para a versão $current")
        }
        if (installing?.isActive != true) {
            ended() // a pergunta do Android ficou sem resposta: dá para tentar de novo
            if (release == null) folder.deleteRecursively()
        }
        schedule()
        if (System.currentTimeMillis() - ui.value.checkedAt !in 0..PAUSE) check(quiet = true)
    }

    fun check() = check(quiet = false)

    private fun check(quiet: Boolean) {
        if (checking?.isActive == true) return
        checking = scope.launch {
            ui.update { it.copy(checking = true) }
            try {
                look()
                if (!quiet && release == null) app.say("Você já tem a versão mais nova")
            } catch (e: IOException) {
                if (quiet) Log.w("Haluvox", "atualização", e) else app.say(app.explain(e, NO_ANSWER))
            } finally {
                ui.update { it.copy(checking = false) }
            }
        }
    }

    private suspend fun look() {
        val json = withContext(Dispatchers.IO) {
            val c = connect(BuildConfig.UPDATES)
            try {
                c.setRequestProperty("Accept", "application/vnd.github+json")
                when (answer(c)) {
                    200 -> c.inputStream.use { it.readBytes() }.decodeToString()
                    404 -> null // nada publicado ainda
                    else -> throw IOException(NO_ANSWER)
                }
            } finally {
                c.disconnect()
            }
        }
        val now = System.currentTimeMillis()
        prefs.edit { putString("release", json); putLong("checked", now) }
        known(json)
        ui.update { it.copy(checkedAt = now) }
    }

    /** A pessoa pediu: baixa e instala. O Android pode mostrar a confirmação dele. */
    fun install() {
        if (release == null || installing?.isActive == true) return
        installing = scope.launch {
            try {
                ui.update { it.copy(progress = 0f) }
                look() // o que foi visto há horas pode já ter sido trocado
                val r = release
                if (r == null) { ended(); app.say("Você já tem a versão mais nova"); return@launch }
                val apk = fetch(r)
                app.settle()
                hand(apk, quiet = false)
                // Daqui em diante é com o Android; a resposta chega em [UpdateReceiver].
            } catch (e: CancellationException) {
                ended()
                throw e
            } catch (e: Exception) {
                ended()
                app.say(app.explain(e, "Não foi possível atualizar"))
            }
        }
    }

    fun stop() { installing?.cancel() }

    internal fun ended() = ui.update { it.copy(progress = null) }

    /** A procura da madrugada. Só instala o que o Android aceitar sem perguntar nada. */
    internal fun overnight(done: () -> Unit): Job = scope.launch {
        try {
            look()
            val r = release
            if (r != null && installing?.isActive != true && canBeAutomatic && ui.value.automatic && allowed()) {
                val apk = fetch(r)
                app.settle()
                hand(apk, quiet = true)
            }
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Log.w("Haluvox", "atualização", e)
        } finally {
            ended()
            done()
        }
    }

    /** A pessoa já deixou o Haluvox instalar aplicativos? */
    fun allowed() = app.packageManager.canRequestPackageInstalls()

    /** Tela do Android onde se dá essa permissão. */
    fun permission() = Intent(Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES, Uri.parse("package:${app.packageName}"))

    fun automatic(on: Boolean) {
        prefs.edit { putBoolean("automatic", on) }
        ui.update { it.copy(automatic = on) }
        schedule()
    }

    private fun schedule() {
        val jobs = app.getSystemService(JobScheduler::class.java)
        if (!canBeAutomatic || !ui.value.automatic) { jobs.cancel(JOB); return }
        if (jobs.getPendingJob(JOB) != null) return // marcar de novo recomeçaria a contagem
        jobs.schedule(
            JobInfo.Builder(JOB, ComponentName(app, UpdateJob::class.java)).setPeriodic(TimeUnit.DAYS.toMillis(1))
                .setRequiredNetworkType(JobInfo.NETWORK_TYPE_UNMETERED).setRequiresDeviceIdle(true).setPersisted(true).build(),
        )
    }

    private fun connect(address: String) = (URL(address).openConnection() as HttpURLConnection).apply {
        connectTimeout = 15_000
        readTimeout = 30_000
        setRequestProperty("User-Agent", "Haluvox")
    }

    private fun answer(c: HttpURLConnection): Int = try { c.responseCode } catch (e: IOException) { throw IOException("Sem conexão com a internet", e) }

    private suspend fun fetch(r: Release): File = withContext(Dispatchers.IO) {
        ui.update { it.copy(progress = 0f) }
        val apk = File(folder, "${r.version}.apk")
        if (!apk.exists() || hash(apk) != r.sha256) {
            folder.deleteRecursively(); folder.mkdirs()
            if (folder.usableSpace < r.size * 2 + SPARE) throw IOException("Falta espaço no celular")
            val part = File(folder, "part")
            try { download(r, part) } catch (e: Exception) { part.delete(); throw e }
            if (!part.renameTo(apk)) throw IOException("Não foi possível guardar a atualização")
        }
        val inside = app.packageManager.getPackageArchiveInfo(apk.path, 0)
        if (inside == null || inside.packageName != app.packageName || PackageInfoCompat.getLongVersionCode(inside) <= PackageInfoCompat.getLongVersionCode(installed)) {
            folder.deleteRecursively()
            throw IOException("A atualização publicada não serve para este app")
        }
        ui.update { it.copy(progress = 1f) }
        apk
    }

    private suspend fun download(r: Release, to: File) {
        val c = connect(r.url)
        try {
            if (answer(c) != 200) throw IOException(NO_ANSWER)
            val sum = MessageDigest.getInstance("SHA-256")
            var got = 0L
            var shown = 0
            to.outputStream().use { out ->
                val chunk = ByteArray(64 * 1024)
                try {
                    c.inputStream.use { input ->
                        while (true) {
                            currentCoroutineContext().ensureActive()
                            val n = input.read(chunk)
                            if (n < 0) break
                            got += n
                            if (got > r.size) break
                            sum.update(chunk, 0, n)
                            out.write(chunk, 0, n)
                            val percent = (got * 100 / r.size).toInt().coerceAtMost(99)
                            if (percent != shown) { shown = percent; ui.update { it.copy(progress = percent / 100f) } }
                        }
                    }
                } catch (e: java.net.SocketException) {
                    throw IOException(CUT, e)
                } catch (e: java.net.SocketTimeoutException) {
                    throw IOException(CUT, e)
                }
            }
            if (got != r.size || sum.digest().hex() != r.sha256) throw IOException(CUT)
        } finally {
            c.disconnect()
        }
    }

    private fun hash(file: File): String {
        val sum = MessageDigest.getInstance("SHA-256")
        file.inputStream().use { input ->
            val chunk = ByteArray(64 * 1024)
            while (true) { val n = input.read(chunk); if (n < 0) break; sum.update(chunk, 0, n) }
        }
        return sum.digest().hex()
    }

    private fun ByteArray.hex() = joinToString("") { "%02x".format(it) }

    /** Entrega o arquivo ao instalador do Android. Se der certo, ele fecha o app e troca a versão. */
    private suspend fun hand(apk: File, quiet: Boolean) = withContext(Dispatchers.IO) {
        val installer = app.packageManager.packageInstaller
        installer.mySessions.forEach { try { installer.abandonSession(it.sessionId) } catch (_: SecurityException) { } } // sobras de uma tentativa anterior
        val params = PackageInstaller.SessionParams(PackageInstaller.SessionParams.MODE_FULL_INSTALL).apply {
            setAppPackageName(app.packageName)
            setSize(apk.length())
            if (Build.VERSION.SDK_INT >= 31) setRequireUserAction(PackageInstaller.SessionParams.USER_ACTION_NOT_REQUIRED)
        }
        val id = installer.createSession(params)
        try {
            installer.openSession(id).use { session ->
                session.openWrite("haluvox", 0, apk.length()).use { out -> apk.inputStream().use { it.copyTo(out) }; session.fsync(out) }
                ensureActive()
                val reply = Intent(app, UpdateReceiver::class.java).putExtra(UpdateReceiver.QUIET, quiet)
                // O instalador escreve a resposta dentro do aviso, por isso ele precisa ser mutável.
                val flags = PendingIntent.FLAG_UPDATE_CURRENT or if (Build.VERSION.SDK_INT >= 31) PendingIntent.FLAG_MUTABLE else 0
                session.commit(PendingIntent.getBroadcast(app, id, reply, flags).intentSender)
            }
        } catch (e: Exception) {
            try { installer.abandonSession(id) } catch (_: SecurityException) { }
            throw e
        }
    }

    private companion object {
        const val JOB = 1
        const val SPARE = 50L * 1024 * 1024
        const val NO_ANSWER = "O GitHub não respondeu. Tente mais tarde"
        const val CUT = "O download foi interrompido. Tente de novo"
        val PAUSE = TimeUnit.HOURS.toMillis(6)
    }
}

/** Resposta do instalador do Android. */
class UpdateReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        val app = context.applicationContext as Haluvox
        val quiet = intent.getBooleanExtra(QUIET, false)
        when (val status = intent.getIntExtra(PackageInstaller.EXTRA_STATUS, PackageInstaller.STATUS_FAILURE)) {
            PackageInstaller.STATUS_PENDING_USER_ACTION -> {
                val ask = IntentCompat.getParcelableExtra(intent, Intent.EXTRA_INTENT, Intent::class.java)
                if (quiet || ask == null) {
                    // De madrugada ninguém responderia: fica para quando a pessoa tocar em atualizar.
                    try { context.packageManager.packageInstaller.abandonSession(intent.getIntExtra(PackageInstaller.EXTRA_SESSION_ID, 0)) } catch (_: SecurityException) { }
                    app.updates.ended()
                } else context.startActivity(ask.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
            }
            PackageInstaller.STATUS_SUCCESS -> app.updates.ended()
            else -> {
                app.updates.ended()
                Log.w("Haluvox", "instalação: $status ${intent.getStringExtra(PackageInstaller.EXTRA_STATUS_MESSAGE)}")
                if (!quiet) when (status) {
                    PackageInstaller.STATUS_FAILURE_ABORTED -> Unit // a pessoa cancelou
                    PackageInstaller.STATUS_FAILURE_STORAGE -> app.say("Falta espaço no celular")
                    PackageInstaller.STATUS_FAILURE_CONFLICT -> app.say("A atualização não combina com o app instalado")
                    PackageInstaller.STATUS_FAILURE_BLOCKED -> app.say("O celular bloqueou a instalação")
                    else -> app.say("Não foi possível atualizar")
                }
            }
        }
    }

    companion object { const val QUIET = "quiet" }
}

/** Uma vez por dia, com o celular parado e no Wi-Fi. */
class UpdateJob : JobService() {
    private var work: Job? = null

    override fun onStartJob(params: JobParameters): Boolean {
        work = (application as Haluvox).updates.overnight { jobFinished(params, false) }
        return true
    }

    override fun onStopJob(params: JobParameters): Boolean { work?.cancel(); return true }
}
