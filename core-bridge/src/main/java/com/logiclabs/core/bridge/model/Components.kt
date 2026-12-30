package com.logiclabs.core.bridge.model

enum class WireColor(val hexArgb: Long, val displayName: String) {
    RED(0xFFFF2222L, "Red (+5V)"),
    BLACK(0xFF222222L, "Black (GND)"),
    BLUE(0xFF2266FFL, "Blue"),
    GREEN(0xFF22BB33L, "Green"),
    YELLOW(0xFFFFDD00L, "Yellow"),
    ORANGE(0xFFFF8800L, "Orange (Clock)"),
    WHITE(0xFFEEEEEEL, "White"),
    GRAY(0xFF888888L, "Gray"),
    PURPLE(0xFF9933CCL, "Purple"),
    BROWN(0xFF884422L, "Brown")
}

data class JumperWire(
    val id: String,
    val startSocket: Int,
    val endSocket: Int,
    val color: WireColor,
    val elevationLevel: Int = 0,
    val isManhattan: Boolean = false
)

data class PlacedIC(
    val id: String,
    val partNumber: String,
    val trench: Int,       // 1 (between block 0 and 1) or 2 (between block 2 and 3)
    val startColumn: Int,  // 0..63
    val isRotated180: Boolean = false
)

sealed class PassiveComponent(
    open val id: String,
    open val socketA: Int,
    open val socketB: Int
) {
    data class Resistor(
        override val id: String,
        override val socketA: Int,
        override val socketB: Int,
        val resistanceOhms: Long = 1000L
    ) : PassiveComponent(id, socketA, socketB) {
        init { require(resistanceOhms > 0) }
    }

    data class Capacitor(
        override val id: String,
        override val socketA: Int,
        override val socketB: Int,
        val capacitancePicoFarads: Long = 100_000L // 100nF
    ) : PassiveComponent(id, socketA, socketB) {
        init { require(capacitancePicoFarads > 0) }
    }

    /** socketA is the anode; socketB is the cathode. */
    data class Led(
        override val id: String,
        override val socketA: Int,
        override val socketB: Int,
        val forwardVoltage: Double = 2.0,
        val dynamicResistanceOhms: Double = 20.0
    ) : PassiveComponent(id, socketA, socketB) {
        init {
            require(forwardVoltage.isFinite() && forwardVoltage > 0)
            require(dynamicResistanceOhms.isFinite() && dynamicResistanceOhms > 0)
        }
    }

    /** socketA is positive; socketB is negative. */
    data class Battery(
        override val id: String,
        override val socketA: Int,
        override val socketB: Int,
        val voltage: Double = 5.0,
        val internalResistanceOhms: Double = 0.0
    ) : PassiveComponent(id, socketA, socketB) {
        init {
            require(voltage.isFinite() && voltage > 0)
            require(internalResistanceOhms.isFinite() && internalResistanceOhms >= 0)
        }
    }

    /** Silicon diode with a piecewise-linear forward characteristic. */
    data class Diode(
        override val id: String,
        override val socketA: Int,
        override val socketB: Int,
        val forwardVoltage: Double = 0.7,
        val dynamicResistanceOhms: Double = 2.0
    ) : PassiveComponent(id, socketA, socketB) {
        init {
            require(forwardVoltage.isFinite() && forwardVoltage > 0)
            require(dynamicResistanceOhms.isFinite() && dynamicResistanceOhms > 0)
        }
    }

    /** Three terminals: A and B are track ends; wiper is the adjustable tap. */
    data class Potentiometer(
        override val id: String,
        override val socketA: Int,
        override val socketB: Int,
        val wiperSocket: Int,
        val resistanceOhms: Long = 10000,
        val position: Double = 0.5
    ) : PassiveComponent(id, socketA, socketB) {
        init {
            require(resistanceOhms > 0)
            require(position.isFinite() && position in 0.0..1.0)
            require(wiperSocket != socketA && wiperSocket != socketB)
        }
        // Small contact resistance keeps endpoint positions well-conditioned.
        val resistanceA get() = (resistanceOhms * position).coerceAtLeast(0.01)
        val resistanceB get() = (resistanceOhms * (1 - position)).coerceAtLeast(0.01)
    }

    data class Switch(
        override val id: String,
        override val socketA: Int,
        override val socketB: Int,
        val closed: Boolean = false
    ) : PassiveComponent(id, socketA, socketB)
}
