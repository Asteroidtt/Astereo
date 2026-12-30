package com.example.mplayer

import android.app.NotificationChannel
import android.app.NotificationManager
import android.content.Context
import android.content.SharedPreferences
import android.os.Handler
import android.os.Looper
import androidx.media3.common.audio.ChannelMixingAudioProcessor
import androidx.media3.common.audio.ChannelMixingMatrix
import androidx.media3.common.util.UnstableApi
import androidx.media3.exoplayer.DefaultRenderersFactory
import androidx.media3.exoplayer.audio.AudioSink
import androidx.media3.exoplayer.audio.DefaultAudioSink
import androidx.media3.session.DefaultMediaNotificationProvider
import androidx.media3.session.MediaSession
import androidx.media3.session.MediaSessionService

@UnstableApi
class PlaybackService : MediaSessionService() {
    private var mediaSession: MediaSession? = null
    private var player: androidx.media3.exoplayer.ExoPlayer? = null
    private val channelMixingAudioProcessor = ChannelMixingAudioProcessor()
    private lateinit var audioChannelPreferences: SharedPreferences
    private val mainHandler = Handler(Looper.getMainLooper())
    private val audioChannelPreferenceListener =
        SharedPreferences.OnSharedPreferenceChangeListener { sharedPreferences, key ->
            if (key == PREF_AUDIO_CHANNEL_MODE) {
                val mode = sharedPreferences.getString(PREF_AUDIO_CHANNEL_MODE, CHANNEL_MODE_STEREO)
                    ?: CHANNEL_MODE_STEREO
                mainHandler.post { applyChannelMode(mode, reconfigureCurrentPlayback = true) }
            }
        }

    override fun onCreate() {
        super.onCreate()
        createPlaybackNotificationChannel()
        setMediaNotificationProvider(
            DefaultMediaNotificationProvider.Builder(this)
                .setChannelId(PLAYBACK_NOTIFICATION_CHANNEL_ID)
                .setChannelName(R.string.playback_notification_channel)
                .build(),
        )
        audioChannelPreferences = getSharedPreferences(PREFERENCES_NAME, MODE_PRIVATE)
        val initialMode = audioChannelPreferences.getString(
            PREF_AUDIO_CHANNEL_MODE,
            CHANNEL_MODE_STEREO,
        ) ?: CHANNEL_MODE_STEREO
        applyChannelMode(initialMode, reconfigureCurrentPlayback = false)
        audioChannelPreferences.registerOnSharedPreferenceChangeListener(
            audioChannelPreferenceListener,
        )
        val renderersFactory = object : DefaultRenderersFactory(this) {
            override fun buildAudioSink(
                context: Context,
                enableFloatOutput: Boolean,
                enableAudioTrackPlaybackParams: Boolean,
            ): AudioSink =
                DefaultAudioSink.Builder(context)
                    .setEnableFloatOutput(enableFloatOutput)
                    .setEnableAudioTrackPlaybackParams(enableAudioTrackPlaybackParams)
                    .setAudioProcessors(arrayOf(channelMixingAudioProcessor))
                    .build()
        }
        val exoPlayer = androidx.media3.exoplayer.ExoPlayer.Builder(this)
            .setRenderersFactory(renderersFactory)
            .setSeekBackIncrementMs(10_000L)
            .setSeekForwardIncrementMs(10_000L)
            .build()
        player = exoPlayer
        mediaSession = MediaSession.Builder(this, exoPlayer).build()
    }

    override fun onGetSession(controllerInfo: MediaSession.ControllerInfo): MediaSession? =
        mediaSession

    override fun onDestroy() {
        audioChannelPreferences.unregisterOnSharedPreferenceChangeListener(
            audioChannelPreferenceListener,
        )
        player?.release()
        player = null
        mediaSession?.release()
        mediaSession = null
        super.onDestroy()
    }

    private fun applyChannelMode(mode: String, reconfigureCurrentPlayback: Boolean) {
        val normalizedMode = mode.takeIf {
            it in setOf(
                CHANNEL_MODE_STEREO,
                CHANNEL_MODE_MONO,
                CHANNEL_MODE_SWAP,
                CHANNEL_MODE_LEFT_ONLY,
                CHANNEL_MODE_RIGHT_ONLY,
            )
        } ?: CHANNEL_MODE_STEREO
        for (inputChannelCount in 1..8) {
            val matrix = when (inputChannelCount) {
                1 -> ChannelMixingMatrix(1, 1, floatArrayOf(1f))
                2 -> stereoMatrixForMode(normalizedMode)
                else -> ChannelMixingMatrix.create(inputChannelCount, inputChannelCount)
            }
            channelMixingAudioProcessor.putChannelMixingMatrix(matrix)
        }

        if (!reconfigureCurrentPlayback) return
        val currentPlayer = player ?: return
        val itemCount = currentPlayer.mediaItemCount
        val currentIndex = currentPlayer.currentMediaItemIndex
        if (itemCount == 0 || currentIndex !in 0 until itemCount) return
        val mediaItems = List(itemCount, currentPlayer::getMediaItemAt)
        val currentPosition = currentPlayer.currentPosition
        val shouldResume = currentPlayer.playWhenReady
        currentPlayer.setMediaItems(mediaItems, currentIndex, currentPosition)
        currentPlayer.prepare()
        currentPlayer.playWhenReady = shouldResume
    }

    private fun stereoMatrixForMode(mode: String): ChannelMixingMatrix {
        val coefficients = when (mode) {
            CHANNEL_MODE_MONO -> floatArrayOf(0.5f, 0.5f, 0.5f, 0.5f)
            CHANNEL_MODE_SWAP -> floatArrayOf(0f, 1f, 1f, 0f)
            CHANNEL_MODE_LEFT_ONLY -> floatArrayOf(1f, 0f, 1f, 0f)
            CHANNEL_MODE_RIGHT_ONLY -> floatArrayOf(0f, 1f, 0f, 1f)
            else -> floatArrayOf(1f, 0f, 0f, 1f)
        }
        return ChannelMixingMatrix(2, 2, coefficients)
    }

    private fun createPlaybackNotificationChannel() {
        val notificationManager = checkNotNull(getSystemService(NotificationManager::class.java)) {
            "NotificationManager is unavailable"
        }
        notificationManager.createNotificationChannel(
            NotificationChannel(
                PLAYBACK_NOTIFICATION_CHANNEL_ID,
                getString(R.string.playback_notification_channel),
                NotificationManager.IMPORTANCE_LOW,
            ),
        )
    }

    companion object {
        private const val PLAYBACK_NOTIFICATION_CHANNEL_ID =
            "com.asteroidt.mediaplayer.playback"
    }
}
