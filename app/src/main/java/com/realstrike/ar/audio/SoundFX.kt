package com.realstrike.ar.audio

import android.content.Context
import android.media.AudioManager
import android.media.ToneGenerator
import android.os.Build
import android.os.VibrationEffect
import android.os.Vibrator

class SoundFX(private val context: Context) {
    private val toneGen = ToneGenerator(AudioManager.STREAM_MUSIC, 85)

    fun playShot() {
        toneGen.startTone(ToneGenerator.TONE_PROP_BEEP2, 60)
        vibrate(45)
    }

    fun playHitmarker(headshot: Boolean) {
        val tone = if (headshot) ToneGenerator.TONE_PROP_ACK else ToneGenerator.TONE_PROP_BEEP
        toneGen.startTone(tone, 90)
    }

    fun playBombBeep() {
        toneGen.startTone(ToneGenerator.TONE_CDMA_ALERT_CALL_GUARD, 120)
    }

    fun playFlashbang() {
        toneGen.startTone(ToneGenerator.TONE_SUP_DIAL, 600)
        vibrate(250)
    }

    fun vibrate(ms: Long) {
        val vibrator = context.getSystemService(Context.VIBRATOR_SERVICE) as? Vibrator ?: return
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            vibrator.vibrate(VibrationEffect.createOneShot(ms, VibrationEffect.DEFAULT_AMPLITUDE))
        } else {
            @Suppress("DEPRECATION")
            vibrator.vibrate(ms)
        }
    }

    fun release() {
        toneGen.release()
    }
}
