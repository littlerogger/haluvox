package com.littlerogger.lensphoto

import android.content.Intent
import android.graphics.Color
import android.net.Uri
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.SystemBarStyle
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.viewModels
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.core.content.IntentCompat
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.littlerogger.lensphoto.ui.App
import com.littlerogger.lensphoto.ui.HaluvoxTheme
import com.littlerogger.lensphoto.ui.Models

class MainActivity : ComponentActivity() {
    private val editor: EditorViewModel by viewModels()
    private val camera: CameraViewModel by viewModels()
    private val gallery: GalleryViewModel by viewModels()
    private val batch: BatchViewModel by viewModels()

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge(SystemBarStyle.dark(Color.TRANSPARENT), SystemBarStyle.dark(Color.TRANSPARENT))
        if (savedInstanceState == null) openFrom(intent)
        setContent {
            val settings by (application as Haluvox).settings.state.collectAsStateWithLifecycle()
            HaluvoxTheme(settings.theme) { App(remember { Models(editor, camera, gallery, batch) }) }
        }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        openFrom(intent)
    }

    /** Fotos enviadas por outros apps ("Compartilhar" ou "Editar com"). */
    private fun openFrom(intent: Intent) {
        val uri = when (intent.action) {
            Intent.ACTION_SEND -> IntentCompat.getParcelableExtra(intent, Intent.EXTRA_STREAM, Uri::class.java)
            Intent.ACTION_EDIT -> intent.data
            else -> null
        }
        // Só conteúdo entregue por provedores: um file:// poderia apontar para dados do próprio app.
        if (uri?.scheme == "content") editor.open(uri)
    }
}
