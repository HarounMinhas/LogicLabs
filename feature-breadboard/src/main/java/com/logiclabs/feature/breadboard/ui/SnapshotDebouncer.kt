package com.logiclabs.feature.breadboard.ui

import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

/** Main-thread owner: coalesce input edits before starting a snapshot. */
internal class SnapshotDebouncer(private val scope: CoroutineScope, private val delayMillis: Long = 300) {
    private var pending: Job? = null
    fun schedule(action: () -> Unit) {
        pending?.cancel()
        pending = scope.launch { delay(delayMillis); action() }
    }
    fun cancel() { pending?.cancel(); pending = null }
}
