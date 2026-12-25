package com.littlerogger.lensphoto.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.saveable.rememberSaveableStateHolder
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.littlerogger.lensphoto.EditorViewModel
import kotlinx.coroutines.flow.mapNotNull

@Composable
fun App(model: EditorViewModel) {
    val ui by model.ui.collectAsStateWithLifecycle()
    var camera by rememberSaveable { mutableStateOf(false) }
    val screens = rememberSaveableStateHolder()
    val snackbar = remember { SnackbarHostState() }
    LaunchedEffect(Unit) {
        model.ui.mapNotNull { it.message }.collect {
            model.message(null)
            snackbar.showSnackbar(it)
        }
    }
    Box(Modifier.fillMaxSize().background(Ink)) {
        when {
            ui.photo != null -> EditorScreen(model, ui)
            camera -> CameraScreen(model, ui) { camera = false }
            // Guarda a posição da galeria enquanto a pessoa edita ou fotografa.
            else -> screens.SaveableStateProvider("home") { HomeScreen(model) { camera = true } }
        }
        ui.busy?.let { label ->
            Box(
                Modifier.fillMaxSize().background(Ink.copy(alpha = 0.72f)).pointerInput(Unit) {
                    awaitPointerEventScope { while (true) awaitPointerEvent().changes.forEach { it.consume() } }
                },
                contentAlignment = Alignment.Center,
            ) {
                Column(horizontalAlignment = Alignment.CenterHorizontally) {
                    CircularProgressIndicator(color = Amber)
                    Text(label, Modifier.padding(top = 16.dp), color = Cream)
                }
            }
        }
        SnackbarHost(snackbar, Modifier.align(Alignment.BottomCenter).navigationBarsPadding().padding(bottom = 180.dp))
    }
}
