package com.logiclabs.feature.breadboard.canvas

import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.rotate
import com.logiclabs.core.bridge.model.PassiveComponent
import kotlin.math.atan2

object PassivePainter {
    private val digits = listOf(Color.Black, Color(0xFF795548), Color.Red,
        Color(0xFFFF9800), Color.Yellow, Color.Green, Color.Blue,
        Color(0xFF9C27B0), Color.Gray, Color.White)
    private val gold = Color(0xFFC9A227)

    fun draw(scope: DrawScope, mapper: BreadboardGeometryMapper, parts: List<PassiveComponent>, currents: Map<String, Double> = emptyMap()) {
        with(scope) {
            for (part in parts) {
                val a = mapper.getSocketPosition(part.socketA)
                val b = mapper.getSocketPosition(part.socketB)
                val center = (a + b) / 2f
                val length = (b - a).getDistance()
                if (length <= 0f) continue
                val half = minOf(19f, length * 0.4f)
                val angle = (atan2(b.y - a.y, b.x - a.x) * 180f / kotlin.math.PI).toFloat()
                drawLine(Color(0xFFBFC4C8), a, b, 3f)
                if (part is PassiveComponent.Potentiometer)
                    drawLine(Color(0xFFBFC4C8), mapper.getSocketPosition(part.wiperSocket), center, 3f)
                rotate(angle, center) {
                    fun body(color: Color) {
                        drawRoundRect(color, Offset(center.x - half, center.y - 7f),
                            Size(half * 2f, 14f), CornerRadius(4f))
                    }
                    fun stripe(x: Float, color: Color) {
                        drawLine(color, Offset(center.x + x * half, center.y - 6f),
                            Offset(center.x + x * half, center.y + 6f), 2.5f)
                    }
                    when (part) {
                        is PassiveComponent.Resistor -> {
                            body(Color(0xFFE0C49A))
                            var value = part.resistanceOhms.toDouble()
                            var exponent = 0
                            while (value >= 100 && exponent < 9) { value /= 10; exponent++ }
                            if (value < 10) { value *= 10; exponent-- }
                            val significant = kotlin.math.round(value).toInt().coerceIn(10, 99)
                            if (exponent in -1..9 && value < 100) {
                                stripe(-0.65f, digits[significant / 10])
                                stripe(-0.25f, digits[significant % 10])
                                stripe(0.15f, if (exponent == -1) gold else digits[exponent])
                                stripe(0.75f, gold)
                            }
                        }
                        is PassiveComponent.Capacitor -> body(Color(0xFF2979A8))
                        is PassiveComponent.Led -> {
                            body(if ((currents[part.id] ?: 0.0) > 0.001) Color(0xFFFF3B40) else Color(0xFF9B2430))
                            stripe(0.75f, Color.White)
                        }
                        is PassiveComponent.Diode -> {
                            body(Color(0xFF263238))
                            stripe(0.75f, Color.LightGray)
                        }
                        is PassiveComponent.Potentiometer -> {
                            body(Color(0xFF287C85))
                            drawCircle(Color.LightGray, 5f, center)
                            val theta = (part.position * 1.5 + 0.75) * kotlin.math.PI
                            drawLine(Color.Black, center, center + Offset(kotlin.math.cos(theta).toFloat() * 5f, kotlin.math.sin(theta).toFloat() * 5f), 2f)
                        }
                        is PassiveComponent.Battery -> {
                            body(Color(0xFF37474F))
                            stripe(-0.65f, Color.Red)
                            stripe(0.65f, Color.Black)
                        }
                        is PassiveComponent.Switch -> {
                            body(Color(0xFF424242))
                            drawLine(Color.White, Offset(center.x - half * 0.65f, center.y),
                                Offset(center.x + half * 0.65f, center.y - if (part.closed) 0f else 5f), 2f)
                        }
                    }
                }
            }
        }
    }
}
