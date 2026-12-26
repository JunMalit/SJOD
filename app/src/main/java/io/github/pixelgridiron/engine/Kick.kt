package io.github.pixelgridiron.engine

import kotlin.math.abs
import kotlin.math.sin

/** Two tap kick: the first tap locks the aim, the second locks the power. */
class Kick(val distance: Int) {
    enum class Stage { AIM, POWER, FLIGHT, DONE }

    var stage = Stage.AIM
        private set
    /** -1 (wide left) to 1 (wide right). */
    var aim = 0f
        private set
    /** 0 to 1. */
    var power = 0f
        private set
    var flight = 0f
        private set
    private var time = 0f

    /** Power needed to reach the crossbar. A 60 yard kick needs a perfect strike. */
    val needed: Float get() = (distance / 62f).coerceIn(0.2f, 0.99f)

    val good: Boolean get() = power >= needed && abs(aim) <= window

    /** Accuracy window shrinks as kicks get longer. */
    val window: Float get() = (0.55f - distance * 0.005f).coerceAtLeast(0.2f)

    fun tap() {
        when (stage) {
            Stage.AIM -> { stage = Stage.POWER; time = 0f }
            Stage.POWER -> stage = Stage.FLIGHT
            else -> {}
        }
    }

    fun update(dt: Float) {
        time += dt
        when (stage) {
            Stage.AIM -> aim = sin(time * 3.6f)
            Stage.POWER -> power = abs(sin(time * 3.0f))
            Stage.FLIGHT -> {
                flight = (flight + dt / 1.3f).coerceAtMost(1f)
                if (flight >= 1f) stage = Stage.DONE
            }
            Stage.DONE -> {}
        }
    }
}
