package com.littlerogger.haluvox

import android.app.Activity
import android.app.LocaleManager
import android.content.Context
import android.content.res.Configuration
import android.content.res.Resources
import android.os.Build
import android.os.LocaleList
import androidx.annotation.PluralsRes
import androidx.annotation.RawRes
import androidx.annotation.StringRes
import androidx.core.content.edit
import java.util.Locale

/** Idiomas em que o app está escrito. [SYSTEM] segue o celular; se ele estiver em outro idioma, o app fala inglês. */
enum class Language(val tag: String, private val own: String?) {
    SYSTEM("", null), PORTUGUESE("pt", "Português"), ENGLISH("en", "English"), SPANISH("es", "Español");

    /** Cada idioma aparece com o próprio nome, para quem não lê o que está na tela. */
    val label get() = own ?: tr(R.string.automatic)
}

/** Os textos do app no idioma escolhido. Vêm de res/values (inglês), values-pt e values-es. */
object Words {
    private const val KEY = "language"
    private var resources: Resources? = null
    private var portuguese: Resources? = null

    /** Idioma em que os textos estão de fato; serve também para datas e números. */
    var locale: Locale = Locale.ENGLISH
        private set

    /** Prepara os textos e devolve [base] no idioma escolhido. Do Android 13 em diante o próprio sistema já faz isso. */
    fun open(base: Context): Context {
        val chosen = if (Build.VERSION.SDK_INT >= 33) "" else prefs(base).getString(KEY, null).orEmpty()
        val context = if (chosen.isEmpty()) base else base.speaking(chosen)
        resources = context.resources
        portuguese = base.speaking(Language.PORTUGUESE.tag).resources
        locale = Locale.forLanguageTag(context.getString(R.string.language_tag))
        return context
    }

    fun chosen(context: Context): Language {
        val tag = if (Build.VERSION.SDK_INT >= 33) context.getSystemService(LocaleManager::class.java).applicationLocales.let { if (it.isEmpty) "" else it[0].language }
        else prefs(context).getString(KEY, null).orEmpty()
        return Language.entries.find { it.tag == tag } ?: Language.SYSTEM
    }

    /** Troca o idioma; a tela se refaz sozinha, no mesmo lugar. */
    fun choose(activity: Activity, language: Language) {
        if (Build.VERSION.SDK_INT >= 33) activity.getSystemService(LocaleManager::class.java).applicationLocales = LocaleList.forLanguageTags(language.tag)
        else {
            prefs(activity).edit { putString(KEY, language.tag) }
            activity.recreate()
        }
    }

    fun get(@StringRes id: Int, args: Array<out Any?>): String {
        val text = resources?.getString(id) ?: return "" // testes sem Android
        return if (args.isEmpty()) text else text.format(locale, *args)
    }

    fun read(@RawRes id: Int): String = checkNotNull(resources).openRawResource(id).bufferedReader().use { it.readText() }

    /** O português também junta o zero ao singular ("0 foto"); aqui o singular é só para um. */
    fun get(@PluralsRes id: Int, n: Int, args: Array<out Any?>): String =
        resources?.getQuantityText(id, if (n == 0) 2 else n)?.toString()?.format(locale, *args).orEmpty()

    /** O texto em português, em qualquer idioma do app: é assim que os nomes dados pelo app ficam guardados. */
    fun stored(@StringRes id: Int): String = portuguese?.getString(id).orEmpty()

    private fun prefs(context: Context) = context.getSharedPreferences("settings", Context.MODE_PRIVATE)

    private fun Context.speaking(tag: String): Context =
        createConfigurationContext(Configuration().apply { fontScale = 0f; setLocale(Locale.forLanguageTag(tag)) }) // zero: mantém o tamanho de letra do celular
}

/** O texto [id] no idioma do app. */
fun tr(@StringRes id: Int, vararg args: Any?): String = Words.get(id, args)

/** O texto [id] no singular ou no plural, conforme [n], que é também o primeiro número do texto. */
fun many(@PluralsRes id: Int, n: Int, vararg more: Any?): String = Words.get(id, n, arrayOf(n, *more))
