package com.littlerogger.haluvox

import android.content.Context
import android.content.Intent
import android.graphics.Color
import android.net.Uri
import android.os.Build
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.SystemBarStyle
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.viewModels
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.core.content.IntentCompat
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.littlerogger.haluvox.ui.App
import com.littlerogger.haluvox.ui.HaluvoxTheme
import com.littlerogger.haluvox.ui.Models
import com.littlerogger.haluvox.ui.OpeningState
import com.littlerogger.haluvox.ui.kit.LocalMoving
import com.littlerogger.haluvox.ui.kit.timeScale

class MainActivity : ComponentActivity() {
    private val editor: EditorViewModel by viewModels()
    private val camera: CameraViewModel by viewModels()
    private val gallery: GalleryViewModel by viewModels()
    private val batch: BatchViewModel by viewModels()
    private val video: VideoViewModel by viewModels()

    override fun attachBaseContext(base: Context) = super.attachBaseContext(Words.open(base))

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge(SystemBarStyle.dark(Color.TRANSPARENT), SystemBarStyle.dark(Color.TRANSPARENT))
        // O anel que o Android mostra ao carregar já cumpriu o papel; daqui em diante quem o desenha é a abertura.
        window.setBackgroundDrawableResource(R.color.background)
        val core = application as Haluvox
        // Só ao abrir o app pelo ícone: quem vem de outro app com uma foto quer a foto.
        val opening = OpeningState(savedInstanceState == null && intent.action == Intent.ACTION_MAIN && core.firstOpening() && core.settings.state.value.motion && timeScale(this) > 0f)
        if (Build.VERSION.SDK_INT >= 31) splashScreen.setOnExitAnimationListener { it.remove(); opening.uncover() } else opening.uncover()
        if (savedInstanceState == null) openFrom(intent)
        setContent {
            val settings by core.settings.state.collectAsStateWithLifecycle()
            HaluvoxTheme(settings.theme) {
                CompositionLocalProvider(LocalMoving provides settings.motion) { App(remember { Models(editor, camera, gallery, batch, video) }, opening) }
            }
        }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        openFrom(intent)
    }

    /** Fotos e vídeos enviados por outros apps ("Compartilhar" ou "Editar com"). */
    private fun openFrom(intent: Intent) {
        val uri = when (intent.action) {
            Intent.ACTION_SEND -> IntentCompat.getParcelableExtra(intent, Intent.EXTRA_STREAM, Uri::class.java)
            Intent.ACTION_EDIT -> intent.data
            else -> null
        }
        // Só conteúdo entregue por provedores: um file:// poderia apontar para dados do próprio app.
        if (uri?.scheme != "content") return
        val kind = intent.type ?: contentResolver.getType(uri)
        if (kind?.startsWith("video/") == true) video.open(uri) else editor.open(uri)
    }
}
