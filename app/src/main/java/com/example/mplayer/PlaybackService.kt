package com.example.mplayer

import android.app.NotificationChannel
import android.app.NotificationManager
import android.media.AudioManager
import android.media.audiofx.DynamicsProcessing
import android.os.Build
import android.os.Bundle
import android.util.Log
import androidx.annotation.RequiresApi
import androidx.media3.common.util.UnstableApi
import androidx.media3.session.DefaultMediaNotificationProvider
import androidx.media3.session.MediaSession
import androidx.media3.session.MediaSessionService
import androidx.media3.session.SessionCommand
import androidx.media3.session.SessionError
import androidx.media3.session.SessionResult
import com.google.common.util.concurrent.Futures
import com.google.common.util.concurrent.ListenableFuture

@UnstableApi
class PlaybackService : MediaSessionService() {
    private var mediaSession: MediaSession? = null
    private var player: androidx.media3.exoplayer.ExoPlayer? = null
    private var dynamicsProcessing: DynamicsProcessing? = null
    private val bandGains = FloatArray(EQUALIZER_FREQUENCIES.size)
    private var equalizerSupported = Build.VERSION.SDK_INT >= Build.VERSION_CODES.P

    private val setEqualizerBandCommand =
        SessionCommand(ACTION_SET_EQUALIZER_BAND, Bundle.EMPTY)

    override fun onCreate() {
        super.onCreate()
        createPlaybackNotificationChannel()
        setMediaNotificationProvider(
            DefaultMediaNotificationProvider.Builder(this)
                .setChannelId(PLAYBACK_NOTIFICATION_CHANNEL_ID)
                .setChannelName(R.string.playback_notification_channel)
                .build(),
        )
        val exoPlayer = androidx.media3.exoplayer.ExoPlayer.Builder(this)
            .setSeekBackIncrementMs(10_000L)
            .setSeekForwardIncrementMs(10_000L)
            .build()
        player = exoPlayer
        val audioSessionId = (getSystemService(AUDIO_SERVICE) as AudioManager)
            .generateAudioSessionId()
        if (audioSessionId > 0) {
            exoPlayer.setAudioSessionId(audioSessionId)
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
                attachEqualizer(audioSessionId)
            } else {
                equalizerSupported = false
            }
        } else {
            equalizerSupported = false
        }
        mediaSession = MediaSession.Builder(this, exoPlayer)
            .setCallback(object : MediaSession.Callback {
                override fun onConnect(
                    session: MediaSession,
                    controller: MediaSession.ControllerInfo,
                ): MediaSession.ConnectionResult {
                    val commands =
                        MediaSession.ConnectionResult.DEFAULT_SESSION_AND_LIBRARY_COMMANDS
                            .buildUpon()
                            .add(setEqualizerBandCommand)
                            .build()
                    return MediaSession.ConnectionResult.AcceptedResultBuilder(session)
                        .setAvailableSessionCommands(commands)
                        .build()
                }

                override fun onCustomCommand(
                    session: MediaSession,
                    controller: MediaSession.ControllerInfo,
                    customCommand: SessionCommand,
                    args: Bundle,
                ): ListenableFuture<SessionResult> {
                    if (customCommand.customAction != ACTION_SET_EQUALIZER_BAND ||
                        Build.VERSION.SDK_INT < Build.VERSION_CODES.P ||
                        !equalizerSupported
                    ) {
                        return Futures.immediateFuture(
                            SessionResult(SessionError.ERROR_NOT_SUPPORTED),
                        )
                    }

                    val index = args.getInt(KEY_BAND_INDEX, -1)
                    val gain = args.getFloat(KEY_BAND_GAIN, Float.NaN)
                    if (index !in bandGains.indices || !gain.isFinite() ||
                        gain !in MIN_GAIN_DB..MAX_GAIN_DB
                    ) {
                        return Futures.immediateFuture(
                            SessionResult(SessionError.ERROR_BAD_VALUE),
                        )
                    }

                    bandGains[index] = gain
                    try {
                        dynamicsProcessing?.setPostEqBandAllChannelsTo(
                            index,
                            DynamicsProcessing.EqBand(
                                true,
                                EQUALIZER_FREQUENCIES[index].toFloat(),
                                gain,
                            ),
                        )
                    } catch (exception: RuntimeException) {
                        equalizerSupported = false
                        Log.w(TAG, "Could not update DynamicsProcessing", exception)
                        return Futures.immediateFuture(
                            SessionResult(SessionError.ERROR_NOT_SUPPORTED),
                        )
                    }
                    return Futures.immediateFuture(SessionResult(SessionResult.RESULT_SUCCESS))
                }
            })
            .build()
    }

    override fun onGetSession(controllerInfo: MediaSession.ControllerInfo): MediaSession? =
        mediaSession

    override fun onDestroy() {
        player?.release()
        player = null
        mediaSession?.release()
        mediaSession = null
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
            try {
                dynamicsProcessing?.release()
            } catch (exception: RuntimeException) {
                Log.w(TAG, "Could not release DynamicsProcessing", exception)
            }
        }
        dynamicsProcessing = null
        super.onDestroy()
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

    @RequiresApi(Build.VERSION_CODES.P)
    private fun attachEqualizer(audioSessionId: Int) {
        if (audioSessionId <= 0) return
        try {
            dynamicsProcessing?.release()
            dynamicsProcessing = null
            val equalizer = DynamicsProcessing.Eq(true, true, EQUALIZER_FREQUENCIES.size)
            EQUALIZER_FREQUENCIES.forEachIndexed { index, frequency ->
                equalizer.setBand(
                    index,
                    DynamicsProcessing.EqBand(true, frequency.toFloat(), bandGains[index]),
                )
            }
            val config = DynamicsProcessing.Config.Builder(
                DynamicsProcessing.VARIANT_FAVOR_FREQUENCY_RESOLUTION,
                2,
                false,
                0,
                false,
                0,
                true,
                EQUALIZER_FREQUENCIES.size,
                false,
            )
                .setPostEqAllChannelsTo(equalizer)
                .build()
            dynamicsProcessing = DynamicsProcessing(0, audioSessionId, config).apply {
                enabled = true
            }
        } catch (exception: RuntimeException) {
            equalizerSupported = false
            Log.w(TAG, "DynamicsProcessing is unavailable for this audio session", exception)
            dynamicsProcessing = null
        }
    }

    companion object {
        const val ACTION_SET_EQUALIZER_BAND =
            "com.asteroidt.mediaplayer.action.SET_EQUALIZER_BAND"
        const val KEY_BAND_INDEX = "band_index"
        const val KEY_BAND_GAIN = "band_gain"

        private const val TAG = "PlaybackService"
        private const val PLAYBACK_NOTIFICATION_CHANNEL_ID =
            "com.asteroidt.mediaplayer.playback"
        private const val MIN_GAIN_DB = -12f
        private const val MAX_GAIN_DB = 12f
        val EQUALIZER_FREQUENCIES = intArrayOf(31, 62, 125, 250, 500, 1_000, 2_000, 4_000, 8_000, 16_000)
    }
}
