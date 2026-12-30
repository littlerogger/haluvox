package com.littlerogger.haluvox.smart

import android.app.ActivityManager
import android.content.Context
import android.os.SystemClock
import android.util.Log
import androidx.core.content.edit
import com.google.ai.edge.litert.Accelerator
import com.google.ai.edge.litert.CompiledModel
import com.google.ai.edge.litert.Environment
import com.google.ai.edge.litert.TensorBuffer
import com.littlerogger.haluvox.BuildConfig
import java.io.File
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext

/**
 * As IAs do app. [gpu] diz quais ganham com a placa de vídeo; [room], quanto ocupam enquanto pensam: as que têm número saem da
 * memória quando param de ser usadas. [extra] é a que não vem no app, e só existe depois de baixada.
 */
enum class Brain(internal val file: String, internal val gpu: Boolean, internal val room: Long = 0, internal val extra: Boolean = false) {
    /** Reconstrói o fundo de um buraco: LaMa. */
    REBUILD("ia/apagar.tflite", gpu = true, room = 1_000_000_000L),
    /** Lê a foto uma vez só, para depois responder a cada toque: MagicTouch. */
    LOOK("ia/achar_ver.tflite", gpu = false),
    TOUCH("ia/achar_tocar.tflite", gpu = false),
    /** Amplia quatro vezes: Real-ESRGAN. */
    ENLARGE("ia/aumentar.tflite", gpu = true),
    /** Acha o estrago e a cor perdida de uma foto antiga. Treinada para o Haluvox, com treino/restaurar.ipynb. */
    RESTORE("ia/restaurar.tflite", gpu = true),
    /** Diz o que está perto e o que está longe: Depth Anything V2. Compactada, é rápida no processador. */
    DISTANCE("ia/distancia.tflite", gpu = false),
    /** Imagina as cores de uma foto em preto e branco: DeOldify. Compactada, já é mais rápida no processador, e ali a cor sai exata. */
    PAINT("ia/colorir-2.tflite", gpu = false, room = 900_000_000L, extra = true);

    internal val heavy get() = room > 0
}

/**
 * Roda as IAs no próprio aparelho, sem internet. Prefere a placa de vídeo, que é mais rápida, mas confere o que ela devolve:
 * em alguns celulares o resultado sai errado, e aí aquela IA passa a usar o processador dali em diante.
 */
class Engine(private val context: Context) {
    /** Cada IA tem o próprio ambiente: num ambiente dividido, a primeira a abrir decidiria se todas usam a placa de vídeo. */
    private class Session(val room: Environment, val model: CompiledModel) {
        val inputs = model.createInputBuffers()
        val outputs = model.createOutputBuffers()
        fun close() { (inputs + outputs).forEach { it.close() }; model.close(); room.close() }
    }

    private val open = HashMap<Brain, Session>()
    private val turn = Mutex()
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
    private var nap: Job? = null
    /** O que já deu errado na placa de vídeo. Uma versão nova do app tenta de novo. */
    private val record = context.getSharedPreferences("ia-${BuildConfig.VERSION_CODE}", Context.MODE_PRIVATE)

    /** Uma rodada de [brain]. [sane] diz se a resposta faz sentido; só é consultado quando ela veio da placa de vídeo. */
    suspend fun run(brain: Brain, inputs: List<FloatArray>, sane: (List<FloatArray>) -> Boolean = { true }): List<FloatArray> = turn.withLock {
        withContext(Dispatchers.Default) {
            val tries = record.getInt(brain.name, 0)
            if (brain.gpu && tries < GIVE_UP) {
                // Anotado antes: se o driver derrubar o app duas vezes, a terceira já vai pelo processador.
                if (open[brain] == null) record.edit(commit = true) { putInt(brain.name, tries + 1) }
                val answer = try { ask(brain, inputs, true) } catch (e: Exception) { Log.w(TAG, "$brain na placa de vídeo", e); null }
                if (answer != null && answer.all { a -> a.none { it.isNaN() } } && sane(answer)) {
                    if (record.getInt(brain.name, 0) != 0) record.edit { remove(brain.name) }
                    return@withContext answer
                }
                Log.w(TAG, "$brain vai pelo processador neste aparelho")
                record.edit { putInt(brain.name, GIVE_UP) }
                forget(brain)
            }
            ask(brain, inputs, false)
        }
    }

    /** Já está na memória, pronta para a próxima. */
    fun awake(brain: Brain) = synchronized(open) { brain in open }

    /** Onde fica, no celular, uma IA que não vem no app. Fora do backup: ela pode ser baixada de novo. */
    fun outside(brain: Brain) = File(context.noBackupFilesDir, brain.file)

    fun has(brain: Brain) = !brain.extra || outside(brain).exists()

    /** Cabe na memória agora? */
    fun fits(brain: Brain): Boolean {
        if (!brain.heavy || awake(brain)) return true
        val memory = ActivityManager.MemoryInfo().also { context.getSystemService(ActivityManager::class.java).getMemoryInfo(it) }
        return !memory.lowMemory && memory.availMem - memory.threshold > brain.room
    }

    /** Solta a memória das IAs grandes. */
    suspend fun rest() = turn.withLock { withContext(Dispatchers.Default) { Brain.entries.filter { it.heavy }.forEach(::forget) } }

    private fun forget(brain: Brain) { synchronized(open) { open.remove(brain) }?.close() }

    /** Quantos números [brain] recebe em cada entrada e devolve em cada saída. */
    internal suspend fun sizes(brain: Brain): Pair<List<Int>, List<Int>> = turn.withLock {
        withContext(Dispatchers.Default) { session(brain, false).let { s -> s.inputs.map { it.readFloat().size } to s.outputs.map { it.readFloat().size } } }
    }

    private fun session(brain: Brain, gpu: Boolean): Session = open[brain] ?: run {
        val options = CompiledModel.Options(if (gpu) setOf(Accelerator.GPU, Accelerator.CPU) else setOf(Accelerator.CPU))
        if (!gpu) options.cpuOptions = CompiledModel.CpuOptions(numThreads = Runtime.getRuntime().availableProcessors().coerceIn(1, 4))
        val room = Environment.create()
        try { Session(room, if (brain.extra) CompiledModel.create(outside(brain).path, options, room) else CompiledModel.create(context.assets, brain.file, options, room)) } catch (e: Exception) { room.close(); throw e }
    }.also { synchronized(open) { open[brain] = it } }

    private fun ask(brain: Brain, inputs: List<FloatArray>, gpu: Boolean): List<FloatArray> {
        val start = SystemClock.elapsedRealtime()
        if (brain.heavy) { nap?.cancel(); Brain.entries.filter { it.heavy && it != brain }.forEach(::forget) } // duas grandes juntas não cabem
        val session = session(brain, gpu)
        val ready = SystemClock.elapsedRealtime()
        return try {
            session.inputs.zip(inputs) { buffer, values -> buffer.writeFloat(values) }
            session.model.run(session.inputs, session.outputs)
            session.outputs.map { it.readFloat() }
        } finally {
            // Quem apaga um objeto costuma apagar outro logo depois; passado um tempo, a memória é devolvida.
            if (brain.heavy) nap = scope.launch { delay(IDLE); rest() }
        }.also { Log.i(TAG, "$brain ${if (gpu) "placa de vídeo" else "processador"}: abriu em ${ready - start} ms, respondeu em ${SystemClock.elapsedRealtime() - ready} ms") }
    }

    private companion object {
        const val TAG = "Haluvox"
        const val GIVE_UP = 2
        const val IDLE = 25_000L
    }
}
