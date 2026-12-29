package uk.me.phi.weartok.ui

import kotlin.math.atan2
import kotlin.math.hypot
import kotlin.math.roundToInt

internal class TapSequence {
    private var last = 0L
    private var x = 0f
    private var y = 0f
    private var count = 0
    fun reset() { count = 0 }

    fun tap(time: Long, px: Float, py: Float, slop: Float): Int {
        if (time - last > GAP || hypot(x-px,y-py) > slop) reset()
        last = time
        x = px
        y = py
        count++
        return count.also { if (it == 3) reset() }
    }

    companion object { const val GAP = 310L }
}

/** Clockwise from 12 o'clock. Clamp at the seam while dragging across it. */
internal fun ringPosition(dx: Float, dy: Float, previous: Float? = null): Float {
    val turn = atan2(dx, -dy) / (2 * Math.PI)
    val value = (if (turn < 0) turn + 1 else turn).toFloat()
    return when {
        previous == null -> value
        previous > .8f && value < .2f -> 1f
        previous < .2f && value > .8f -> 0f
        else -> value
    }
}

internal class PlaybackVolume {
    private var position = 0f
    val percent get() = position.roundToInt()
    val audible get() = percent > 0
    // Use a finer gain curve at quiet levels. Leave the system media volume alone.
    val gain get() = (percent / 100f).let { it * it }

    fun turn(delta: Float) {
        position = (position + delta * 6f).coerceIn(0f, 100f)
    }
}

/** A long press owns the gesture until release, including after a slight finger drift. */
internal class SpeedHold(
    private val schedule:(Runnable,Long)->Unit,
    private val remove:(Runnable)->Unit,
    private val start:()->Boolean,
    private val restore:()->Unit
) {
    private var armed=false
    var active=false
        private set
    private val trigger=Runnable {
        if (armed) {
            armed=false
            active=start()
        }
    }
    fun arm() {
        cancel()
        armed=true
        schedule(trigger,DELAY)
    }
    fun cancel() {
        if (armed) remove(trigger)
        armed=false
        if (active) {
            active=false
            restore()
        }
    }
    companion object { const val DELAY=430L }
}

/** Movement and velocity use screens and screens/second, independent of watch size. */
internal object PageMotion {
    fun commit(offset: Float, velocity: Float): Int {
        val direction = if (offset > 0) 1 else -1
        val momentum = (velocity * direction).coerceIn(0f, 3f)
        val threshold = .34f - .075f * momentum
        return if (kotlin.math.abs(offset) >= threshold) direction else 0
    }

    fun resisted(offset: Float): Float = offset / (3f + 6f * kotlin.math.abs(offset))
}

/** Distances are fractions of one screen, positive towards the left. */
internal object DetailsSwipe {
    fun starts(dx:Float,dy:Float,slop:Int) = -dx>slop && -dx>kotlin.math.abs(dy)*1.15f

    fun opens(distance:Float,speed:Float):Boolean {
        // A quick reversal cancels a partial reveal even after passing the slow threshold.
        val projected=distance+speed.coerceIn(-2f,2f)*.07f
        return distance>=.09f && projected>=.22f
    }
}

internal class CrownMotion {
    private var last = 0L
    private var locked = false
    var offset = 0f
        private set
    var velocity = 0f
        private set

    fun reset() {
        last = 0L
        locked = false
        offset = 0f
        velocity = 0f
    }

    fun turn(delta: Float, now: Long): Boolean {
        val gap = now - last
        if (gap >= IDLE) reset()
        last = now
        if (locked) return false
        val move = delta * .10f
        // Smooth noisy, closely spaced events. A single tick never counts as a fling.
        val dt = if (gap >= IDLE || offset == 0f) 90L else gap.coerceAtLeast(20L)
        val rate = (move * 1000f / dt).coerceIn(-5f,5f)
        velocity = if (velocity * rate <= 0f) rate else velocity * .35f + rate * .65f
        offset = (offset + move).coerceIn(-1f,1f)
        return true
    }

    fun lock() { locked = true }
    companion object { const val IDLE = 290L }
}
