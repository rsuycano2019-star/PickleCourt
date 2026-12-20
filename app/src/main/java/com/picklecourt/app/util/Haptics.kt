package com.picklecourt.app.util

import android.content.Context
import android.os.Build
import android.os.VibrationEffect
import android.os.Vibrator
import android.os.VibratorManager
import com.picklecourt.app.engine.RallyEvent

class Haptics(context: Context) {

    @Volatile
    var enabled: Boolean = true

    private val vibrator: Vibrator? = try {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            context.getSystemService(VibratorManager::class.java)?.defaultVibrator
        } else {
            @Suppress("DEPRECATION")
            context.getSystemService(Vibrator::class.java)
        }
    } catch (_: Throwable) {
        null
    }

    fun tap() = oneShot(20)
    fun point() = oneShot(45)
    fun secondServer() = waveform(longArrayOf(0, 30, 70, 30))
    fun sideOut() = waveform(longArrayOf(0, 70, 80, 70))
    fun alert() = waveform(longArrayOf(0, 120, 90, 120))
    fun win() = waveform(longArrayOf(0, 80, 60, 80, 60, 300))

    /** Picks the strongest pattern for a set of engine events. */
    fun forEvents(events: Set<RallyEvent>) {
        when {
            RallyEvent.GAME_OVER in events -> win()
            RallyEvent.MIDPOINT in events || RallyEvent.GAME_POINT in events -> alert()
            RallyEvent.SIDE_OUT in events -> sideOut()
            RallyEvent.SECOND_SERVER in events -> secondServer()
            RallyEvent.POINT in events -> point()
        }
    }

    private fun oneShot(ms: Long) {
        if (!enabled) return
        val v = vibrator ?: return
        try {
            if (v.hasVibrator()) v.vibrate(VibrationEffect.createOneShot(ms, VibrationEffect.DEFAULT_AMPLITUDE))
        } catch (_: Throwable) {
        }
    }

    private fun waveform(pattern: LongArray) {
        if (!enabled) return
        val v = vibrator ?: return
        try {
            if (v.hasVibrator()) v.vibrate(VibrationEffect.createWaveform(pattern, -1))
        } catch (_: Throwable) {
        }
    }
}
