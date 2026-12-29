package com.logiclabs.feature.breadboard.ui

import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.platform.LocalLifecycleOwner
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import com.logiclabs.core.circuit.SimulationController
import kotlinx.coroutines.Job

/** Stop pending and active analysis when the owning UI enters the background. */
internal fun stopAnalysis(controller: SimulationController, preparation: Job?, cancelPending: () -> Unit = {}) {
    cancelPending()
    preparation?.cancel()
    controller.requestInvalidation()
}

@Composable
internal fun StopAnalysisOnBackground(onStop: () -> Unit) {
    val owner = LocalLifecycleOwner.current
    val currentOnStop by rememberUpdatedState(onStop)
    DisposableEffect(owner) {
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_STOP) currentOnStop()
        }
        owner.lifecycle.addObserver(observer)
        onDispose { owner.lifecycle.removeObserver(observer) }
    }
}
