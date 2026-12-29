package com.logiclabs.feature.breadboard.ui

import com.logiclabs.core.circuit.SimulationController

/** Null denotes an analysis of an independent imported netlist (or no board result). */
internal fun <T> invalidateObsoleteBoardAnalysis(
    analyzedVersion: T?, currentVersion: T, controller: SimulationController, cancelPreparation: () -> Unit
): Boolean {
    if (analyzedVersion == null || analyzedVersion == currentVersion) return false
    cancelPreparation()
    controller.requestInvalidation()
    return true
}
