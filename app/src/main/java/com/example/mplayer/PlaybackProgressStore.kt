package com.example.mplayer

import android.content.Context
import android.net.Uri

class PlaybackProgressStore(context: Context) {
    private val preferences = context.applicationContext.getSharedPreferences(
        PREFERENCES_NAME,
        Context.MODE_PRIVATE,
    )

    fun saveProgress(uri: String, positionMs: Long, durationMs: Long) {
        if (positionMs <= 0L || durationMs <= 0L) return
        val normalizedPosition = positionMs.coerceAtLeast(0L)
        val completed = durationMs > 0L &&
            normalizedPosition >= (durationMs * 0.95).toLong()
        preferences.edit()
            .putLong(progressKey(uri), if (completed) 0L else normalizedPosition)
            .apply()
    }

    fun clearProgress(uri: String) {
        preferences.edit().remove(progressKey(uri)).apply()
    }

    fun getProgress(uri: String): Long =
        preferences.getLong(progressKey(uri), 0L).coerceAtLeast(0L)

    fun getAllProgress(): Map<String, Long> =
        preferences.all.mapNotNull { (key, value) ->
            if (key.startsWith(PROGRESS_KEY_PREFIX) && value is Long) {
                Uri.decode(key.removePrefix(PROGRESS_KEY_PREFIX)) to value.coerceAtLeast(0L)
            } else {
                null
            }
        }.toMap()

    private fun progressKey(uri: String): String = PROGRESS_KEY_PREFIX + Uri.encode(uri)

    private companion object {
        const val PREFERENCES_NAME = "astereo_media_progress"
        const val PROGRESS_KEY_PREFIX = "progress:"
    }
}
