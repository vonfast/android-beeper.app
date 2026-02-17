package com.example.piippari

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.media.MediaPlayer
import androidx.core.net.toUri
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

class AlarmReceiver : BroadcastReceiver() {

    override fun onReceive(context: Context, intent: Intent) {
        val soundUriString = intent.getStringExtra(AlarmReceiverExtras.SOUND_URI)
        val soundToPlay =
            soundUriString?.toUri() ?: "android.resource://${context.packageName}/${R.raw.beep}".toUri()

        val mediaPlayer = MediaPlayer.create(context, soundToPlay)
        mediaPlayer?.start()

        val pendingResult = goAsync()
        CoroutineScope(Dispatchers.IO).launch {
            try {
                delay(5000)
                mediaPlayer?.stop()
                mediaPlayer?.release()
            } finally {
                pendingResult.finish()
            }
        }
    }
}
