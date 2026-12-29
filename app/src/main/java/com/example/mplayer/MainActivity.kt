package com.example.mplayer

import android.Manifest
import android.content.ComponentName
import android.content.ContentUris
import android.content.Context
import android.content.pm.ActivityInfo
import android.content.pm.PackageManager
import android.content.res.Configuration
import android.media.AudioManager
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.os.CountDownTimer
import android.os.Handler
import android.os.Looper
import android.provider.OpenableColumns
import android.provider.MediaStore
import android.util.Log
import android.view.GestureDetector
import android.view.MotionEvent
import android.view.View
import android.view.ViewConfiguration
import android.view.ViewGroup
import android.widget.Button
import android.widget.FrameLayout
import android.widget.ImageButton
import android.widget.LinearLayout
import android.widget.NumberPicker
import android.widget.PopupMenu
import android.widget.SeekBar
import android.widget.TextView
import android.widget.Toast
import androidx.activity.result.contract.ActivityResultContracts
import androidx.activity.OnBackPressedCallback
import androidx.appcompat.app.AlertDialog
import androidx.appcompat.app.AppCompatActivity
import androidx.core.content.ContextCompat
import androidx.core.graphics.Insets
import androidx.core.os.bundleOf
import androidx.core.view.ViewCompat
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.WindowInsetsControllerCompat
import androidx.lifecycle.lifecycleScope
import androidx.media3.common.C
import androidx.media3.common.MediaItem as PlayerMediaItem
import androidx.media3.common.MediaMetadata
import androidx.media3.common.MimeTypes
import androidx.media3.common.PlaybackException
import androidx.media3.common.TrackGroup
import androidx.media3.common.TrackSelectionOverride
import androidx.media3.common.Tracks
import androidx.media3.common.util.UnstableApi
import androidx.media3.session.MediaController
import androidx.media3.session.SessionCommand
import androidx.media3.session.SessionToken
import androidx.media3.ui.AspectRatioFrameLayout
import androidx.recyclerview.widget.LinearLayoutManager
import androidx.recyclerview.widget.RecyclerView
import com.google.android.material.button.MaterialButton
import com.google.android.material.tabs.TabLayout
import com.google.common.util.concurrent.ListenableFuture
import java.util.Locale
import java.util.concurrent.ExecutionException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

@UnstableApi
class MainActivity : AppCompatActivity() {
    private companion object {
        const val DOUBLE_TAP_SEEK_MS = 10_000L
        const val SEEK_TAP_SEQUENCE_TIMEOUT_MS = 1_000L
        const val MAX_SEEK_TAP_COUNT = 1_000
        const val SEEK_INDICATOR_VISIBLE_MS = 600L
        const val SEEK_INDICATOR_FADE_IN_MS = 80L
        const val SEEK_INDICATOR_FADE_OUT_MS = 150L
        const val TAG = "MainActivity"
    }

    private data class TrackOption(
        val label: String,
        val trackGroup: TrackGroup? = null,
        val trackIndex: Int = -1,
        val trackType: Int = C.TRACK_TYPE_UNKNOWN,
        val action: TrackAction = TrackAction.SELECT,
    )

    private enum class TrackAction {
        SELECT,
        DISABLE_SUBTITLES,
        OPEN_EXTERNAL_SUBTITLE,
    }

    private enum class GestureMode {
        NONE,
        BRIGHTNESS,
        VOLUME,
        SEEK,
    }

    private lateinit var rootContent: LinearLayout
    private lateinit var topBar: View
    private lateinit var playerContainer: FrameLayout
    private lateinit var playerView: androidx.media3.ui.PlayerView
    private lateinit var nowPlaying: TextView
    private lateinit var playerDivider: View
    private lateinit var emptyState: TextView
    private lateinit var controllerTopBar: View
    private lateinit var controllerBottomBar: View
    private lateinit var mediaAdapter: MediaAdapter
    private lateinit var mediaTabs: TabLayout
    private lateinit var mediaList: RecyclerView
    private lateinit var aspectRatioButton: Button
    private lateinit var titleText: TextView
    private lateinit var gestureOverlay: FrameLayout
    private lateinit var brightnessIndicator: View
    private lateinit var volumeIndicator: View
    private lateinit var brightnessBar: FrameLayout
    private lateinit var brightnessLevel: View
    private lateinit var volumeBar: FrameLayout
    private lateinit var volumeLevel: View
    private lateinit var volumePercent: TextView
    private lateinit var seekPreview: TextView
    private lateinit var seekLeftIndicator: TextView
    private lateinit var seekRightIndicator: TextView
    private lateinit var speedBoostIndicator: TextView
    private lateinit var unlockButton: ImageButton
    private lateinit var audioManager: AudioManager
    private lateinit var gestureDetector: GestureDetector
    private val gestureHandler = Handler(Looper.getMainLooper())
    private var pendingTapRunnable: Runnable? = null
    private var gestureMode = GestureMode.NONE
    private var gestureStartX = 0f
    private var gestureStartY = 0f
    private var gestureStartPosition = 0L
    private var gesturePreviewPosition = 0L
    private var gestureStartBrightness = 0.5f
    private var gestureStartVolume = 0
    private var gestureWasRecognized = false
    private var gestureStartedInDeadZone = false
    private var touchDownX = 0f
    private var touchDownY = 0f
    private var previousTapX = 0f
    private var previousTapY = 0f
    private var previousTapUpTimeMs = 0L
    private var seekTapDirection = 0
    private var seekTapCount = 0
    private var lastSeekTapTimeMs = 0L
    private var previousPlaybackSpeed = 1f
    private var isSpeedBoostActive = false
    private var screenLocked = false
    private var sleepTimer: CountDownTimer? = null
    private val hideGestureIndicators = Runnable {
        gestureOverlay.visibility = View.GONE
        brightnessIndicator.visibility = View.GONE
        volumeIndicator.visibility = View.GONE
        seekPreview.visibility = View.GONE
        updateGestureOverlayVisibility()
    }
    private val hideSeekIndicators = Runnable {
        listOf(seekLeftIndicator, seekRightIndicator).forEach { indicator ->
            if (indicator.visibility == View.VISIBLE) {
                indicator.animate()
                    .cancel()
                indicator.animate()
                    .alpha(0f)
                    .setDuration(SEEK_INDICATOR_FADE_OUT_MS)
                    .withEndAction {
                        indicator.visibility = View.GONE
                        updateGestureOverlayVisibility()
                    }
                    .start()
            }
        }
    }
    private var mediaItems: List<MediaItemModel> = emptyList()
    private var displayedItems: List<MediaItemModel> = emptyList()
    private var scanError: String? = null
    private var controller: MediaController? = null
    private var controllerFuture: ListenableFuture<MediaController>? = null
    private var pendingDocument: Uri? = null
    private var isFullscreen = false
    private var aspectRatioMode = AspectRatioFrameLayout.RESIZE_MODE_FIT
    private val equalizerGains = FloatArray(PlaybackService.EQUALIZER_FREQUENCIES.size)
    private lateinit var fullscreenBackCallback: OnBackPressedCallback

    private val permissionRequest = registerForActivityResult(
        ActivityResultContracts.RequestMultiplePermissions(),
    ) {
        if (hasAnyMediaPermission()) {
            scanLocalMedia()
        } else {
            showEmptyState(getString(R.string.media_permission_denied))
        }
    }

    private val openDocument = registerForActivityResult(
        ActivityResultContracts.OpenDocument(),
    ) { uri ->
        if (uri != null) {
            playDocument(uri)
        }
    }

    private val openSubtitleDocument = registerForActivityResult(
        ActivityResultContracts.OpenDocument(),
    ) { uri ->
        if (uri != null) loadExternalSubtitle(uri)
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_main)
        rootContent = findViewById(R.id.main_content)
        topBar = findViewById(R.id.top_bar)
        playerContainer = findViewById(R.id.player_container)
        playerView = findViewById(R.id.player_view)
        controllerTopBar = requireNotNull(playerView.findViewById(R.id.exo_top_bar))
        controllerBottomBar = requireNotNull(playerView.findViewById(R.id.exo_bottom_bar))
        nowPlaying = findViewById(R.id.now_playing)
        playerDivider = findViewById(R.id.player_divider)
        emptyState = findViewById(R.id.empty_state)
        mediaTabs = findViewById(R.id.media_tabs)
        mediaList = findViewById(R.id.media_list)
        aspectRatioButton = playerView.findViewById(R.id.btn_aspect_ratio)
        titleText = playerView.findViewById(R.id.tv_video_title)
        gestureOverlay = findViewById(R.id.gesture_overlay)
        brightnessIndicator = findViewById(R.id.brightness_indicator)
        volumeIndicator = findViewById(R.id.volume_indicator)
        brightnessBar = findViewById(R.id.brightness_bar)
        brightnessLevel = findViewById(R.id.brightness_level)
        volumeBar = findViewById(R.id.volume_bar)
        volumeLevel = findViewById(R.id.volume_level)
        volumePercent = findViewById(R.id.volume_percent)
        seekPreview = findViewById(R.id.seek_preview)
        seekLeftIndicator = findViewById(R.id.seek_left_indicator)
        seekRightIndicator = findViewById(R.id.seek_right_indicator)
        speedBoostIndicator = findViewById(R.id.speed_boost_indicator)
        unlockButton = findViewById(R.id.btn_unlock)
        audioManager = getSystemService(Context.AUDIO_SERVICE) as AudioManager
        mediaAdapter = MediaAdapter(::playMediaAt)
        aspectRatioButton.setOnClickListener { toggleAspectRatio() }
        playerView.setFullscreenButtonClickListener { fullscreen -> toggleFullscreen(fullscreen) }
        updateAspectRatioButton()
        playerView.findViewById<View>(R.id.btn_back).setOnClickListener { returnToMediaList() }
        playerView.findViewById<View>(R.id.btn_track_selector)
            .setOnClickListener { showTrackSelector() }
        playerView.findViewById<View>(R.id.btn_more_options)
            .setOnClickListener { showMoreOptions(it) }
        playerView.findViewById<View>(R.id.btn_lock)
            .setOnClickListener { setScreenLocked(true) }
        playerView.findViewById<View>(R.id.btn_speed)
            .setOnClickListener { showPlaybackSpeedPicker() }
        unlockButton.setOnClickListener { setScreenLocked(false) }
        playerView.setOnTouchListener { view, event ->
            if (event.actionMasked == MotionEvent.ACTION_DOWN) {
                touchDownX = event.x
                touchDownY = event.y
                gestureStartedInDeadZone = isInGestureDeadZone(event)
                if (gestureStartedInDeadZone) {
                    previousTapUpTimeMs = 0L
                    seekTapDirection = 0
                    seekTapCount = 0
                    lastSeekTapTimeMs = 0L
                    return@setOnTouchListener false
                }
            }
            if (event.actionMasked == MotionEvent.ACTION_UP ||
                event.actionMasked == MotionEvent.ACTION_CANCEL
            ) {
                restoreTemporarySpeedBoost()
            }
            if (gestureStartedInDeadZone) {
                if (event.actionMasked == MotionEvent.ACTION_UP ||
                    event.actionMasked == MotionEvent.ACTION_CANCEL
                ) {
                    gestureStartedInDeadZone = false
                }
                return@setOnTouchListener false
            }
            val isTapRelease = event.actionMasked == MotionEvent.ACTION_UP &&
                !screenLocked &&
                gestureMode == GestureMode.NONE &&
                !gestureWasRecognized
            val handled = handlePlayerTouch(event)
            if (isTapRelease) {
                handleTapRelease(view, event)
            }
            handled
        }
        initializeGestureDetector()

        fullscreenBackCallback = object : OnBackPressedCallback(false) {
            override fun handleOnBackPressed() {
                toggleFullscreen()
            }
        }
        onBackPressedDispatcher.addCallback(this, fullscreenBackCallback)

        WindowCompat.setDecorFitsSystemWindows(window, false)
        installControllerInsetsListeners()
        ViewCompat.setOnApplyWindowInsetsListener(rootContent) { view, windowInsets ->
            val safeInsets = if (isFullscreen) {
                Insets.NONE
            } else {
                windowInsets.getInsets(
                    WindowInsetsCompat.Type.systemBars() or
                        WindowInsetsCompat.Type.displayCutout(),
                )
            }
            view.setPadding(
                dp(14) + safeInsets.left,
                dp(8) + safeInsets.top,
                dp(14) + safeInsets.right,
                safeInsets.bottom,
            )
            windowInsets
        }

        mediaTabs.addTab(mediaTabs.newTab().setText(R.string.audio))
        mediaTabs.addTab(mediaTabs.newTab().setText(R.string.video))
        mediaTabs.addOnTabSelectedListener(object : TabLayout.OnTabSelectedListener {
            override fun onTabSelected(tab: TabLayout.Tab) {
                renderSelectedMedia()
            }

            override fun onTabUnselected(tab: TabLayout.Tab) = Unit

            override fun onTabReselected(tab: TabLayout.Tab) = Unit
        })

        mediaList.apply {
            layoutManager = LinearLayoutManager(this@MainActivity)
            adapter = mediaAdapter
        }
        findViewById<MaterialButton>(R.id.open_file).setOnClickListener {
            openDocument.launch(arrayOf("audio/*", "video/*"))
        }
        findViewById<MaterialButton>(R.id.equalizer).setOnClickListener {
            showEqualizer()
        }
        ViewCompat.requestApplyInsets(rootContent)

        connectToPlaybackService()
        ensureMediaPermissions()
    }

    override fun onDestroy() {
        gestureHandler.removeCallbacksAndMessages(null)
        restoreTemporarySpeedBoost()
        sleepTimer?.cancel()
        playerView.player = null
        controller = null
        controllerFuture?.let(MediaController::releaseFuture)
        controllerFuture = null
        super.onDestroy()
    }

    override fun onConfigurationChanged(newConfig: Configuration) {
        super.onConfigurationChanged(newConfig)
        rootContent.requestLayout()
        playerContainer.requestLayout()
        playerView.requestLayout()
    }

    private fun connectToPlaybackService() {
        val token = SessionToken(this, ComponentName(this, PlaybackService::class.java))
        val future = MediaController.Builder(this, token).buildAsync()
        controllerFuture = future
        future.addListener(
            {
                try {
                    val mediaController = future.get()
                    controller = mediaController
                    playerView.player = mediaController
                    mediaController.addListener(object : androidx.media3.common.Player.Listener {
                        override fun onPlayerError(error: PlaybackException) {
                            Log.e(TAG, "Playback failed: ${error.errorCodeName}", error)
                            showToast(getString(R.string.playback_format_unsupported))
                        }

                        override fun onMediaItemTransition(
                            mediaItem: PlayerMediaItem?,
                            reason: Int,
                        ) {
                            val title = mediaItem?.mediaMetadata?.title
                                ?: getString(R.string.now_playing)
                            nowPlaying.text = title
                            titleText.text = title
                            updateSpeedButton()
                        }

                        override fun onPlaybackParametersChanged(
                            playbackParameters: androidx.media3.common.PlaybackParameters,
                        ) {
                            updateSpeedButton()
                        }
                    })
                    pendingDocument?.let { uri ->
                        pendingDocument = null
                        playDocument(uri)
                    }
                } catch (exception: ExecutionException) {
                    showToast(getString(R.string.file_open_error))
                } catch (exception: InterruptedException) {
                    Thread.currentThread().interrupt()
                    showToast(getString(R.string.file_open_error))
                }
            },
            ContextCompat.getMainExecutor(this),
        )
    }

    private fun ensureMediaPermissions() {
        val requestedPermissions = mediaPermissions()
        val missingPermissions = requestedPermissions.filter {
            ContextCompat.checkSelfPermission(this, it) != PackageManager.PERMISSION_GRANTED
        }
        if (missingPermissions.isNotEmpty()) {
            permissionRequest.launch(missingPermissions.toTypedArray())
        } else {
            scanLocalMedia()
        }
    }

    private fun mediaPermissions(): Array<String> {
        val mediaPermissions = when {
            Build.VERSION.SDK_INT >= 34 -> arrayOf(
                Manifest.permission.READ_MEDIA_AUDIO,
                Manifest.permission.READ_MEDIA_VIDEO,
                Manifest.permission.READ_MEDIA_VISUAL_USER_SELECTED,
            )
            Build.VERSION.SDK_INT >= 33 -> arrayOf(
                Manifest.permission.READ_MEDIA_AUDIO,
                Manifest.permission.READ_MEDIA_VIDEO,
            )
            else -> arrayOf(Manifest.permission.READ_EXTERNAL_STORAGE)
        }
        return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            mediaPermissions + Manifest.permission.POST_NOTIFICATIONS
        } else {
            mediaPermissions
        }
    }

    private fun hasAnyMediaPermission(): Boolean {
        val readablePermissions = when {
            Build.VERSION.SDK_INT >= 34 -> arrayOf(
                Manifest.permission.READ_MEDIA_AUDIO,
                Manifest.permission.READ_MEDIA_VIDEO,
                Manifest.permission.READ_MEDIA_VISUAL_USER_SELECTED,
            )
            Build.VERSION.SDK_INT >= 33 -> arrayOf(
                Manifest.permission.READ_MEDIA_AUDIO,
                Manifest.permission.READ_MEDIA_VIDEO,
            )
            else -> arrayOf(Manifest.permission.READ_EXTERNAL_STORAGE)
        }
        return readablePermissions.any {
            ContextCompat.checkSelfPermission(this, it) == PackageManager.PERMISSION_GRANTED
        }
    }

    private fun canReadAudio(): Boolean {
        val permission = if (Build.VERSION.SDK_INT >= 33) {
            Manifest.permission.READ_MEDIA_AUDIO
        } else {
            Manifest.permission.READ_EXTERNAL_STORAGE
        }
        return ContextCompat.checkSelfPermission(this, permission) ==
            PackageManager.PERMISSION_GRANTED
    }

    private fun canReadVideo(): Boolean {
        if (Build.VERSION.SDK_INT < 33) {
            return ContextCompat.checkSelfPermission(
                this,
                Manifest.permission.READ_EXTERNAL_STORAGE,
            ) == PackageManager.PERMISSION_GRANTED
        }
        val hasFullAccess = ContextCompat.checkSelfPermission(
            this,
            Manifest.permission.READ_MEDIA_VIDEO,
        ) == PackageManager.PERMISSION_GRANTED
        val hasSelectedAccess = Build.VERSION.SDK_INT >= 34 &&
            ContextCompat.checkSelfPermission(
                this,
                Manifest.permission.READ_MEDIA_VISUAL_USER_SELECTED,
            ) == PackageManager.PERMISSION_GRANTED
        return hasFullAccess || hasSelectedAccess
    }

    private fun scanLocalMedia() {
        lifecycleScope.launch {
            val result = withContext(Dispatchers.IO) {
                try {
                    readLocalMedia()
                } catch (exception: SecurityException) {
                    null
                }
            }
            if (result == null) {
                showEmptyState(getString(R.string.media_scan_error))
                return@launch
            }
            scanError = null
            mediaItems = result
            renderSelectedMedia()
        }
    }

    private fun readLocalMedia(): List<MediaItemModel> {
        val items = mutableListOf<MediaItemModel>()
        if (canReadAudio()) {
            queryMedia(
                MediaStore.Audio.Media.EXTERNAL_CONTENT_URI,
                isVideo = false,
            ).let(items::addAll)
        }
        if (canReadVideo()) {
            queryMedia(
                MediaStore.Video.Media.EXTERNAL_CONTENT_URI,
                isVideo = true,
            ).let(items::addAll)
        }
        return items.sortedBy { it.title.lowercase() }
    }

    private fun queryMedia(collection: Uri, isVideo: Boolean): List<MediaItemModel> {
        val projection = arrayOf(
            MediaStore.MediaColumns._ID,
            MediaStore.MediaColumns.DISPLAY_NAME,
            MediaStore.MediaColumns.TITLE,
            MediaStore.MediaColumns.MIME_TYPE,
            MediaStore.MediaColumns.DURATION,
        )
        val result = mutableListOf<MediaItemModel>()
        contentResolver.query(
            collection,
            projection,
            null,
            null,
            "${MediaStore.MediaColumns.TITLE} COLLATE NOCASE ASC",
        )?.use { cursor ->
            val idColumn = cursor.getColumnIndexOrThrow(MediaStore.MediaColumns._ID)
            val nameColumn = cursor.getColumnIndexOrThrow(MediaStore.MediaColumns.DISPLAY_NAME)
            val titleColumn = cursor.getColumnIndexOrThrow(MediaStore.MediaColumns.TITLE)
            val mimeColumn = cursor.getColumnIndexOrThrow(MediaStore.MediaColumns.MIME_TYPE)
            val durationColumn = cursor.getColumnIndexOrThrow(MediaStore.MediaColumns.DURATION)
            while (cursor.moveToNext()) {
                val id = cursor.getLong(idColumn)
                val displayName = cursor.getString(nameColumn).orEmpty()
                val mimeType = cursor.getString(mimeColumn)
                val title = cursor.getString(titleColumn)
                    ?.takeIf(String::isNotBlank)
                    ?: displayName
                    .takeIf(String::isNotBlank)
                    ?: getString(R.string.unknown_media)
                val fileExtension = displayName.substringAfterLast('.', "")
                    .takeIf { it.isNotBlank() && displayName.lastIndexOf('.') > 0 }
                val fileType = fileExtension?.uppercase(Locale.ROOT)
                    ?: mimeType?.substringAfter('/')?.substringBefore(';')
                        ?.takeIf(String::isNotBlank)
                        ?.uppercase(Locale.ROOT)
                    ?: getString(R.string.unknown_file_type)
                result += MediaItemModel(
                    uri = ContentUris.withAppendedId(collection, id),
                    title = title,
                    fileType = fileType,
                    mimeType = mimeType,
                    durationMs = cursor.getLong(durationColumn),
                    isVideo = isVideo,
                )
            }
        }
        return result
    }

    private fun playMediaAt(position: Int) {
        val mediaController = controller ?: return
        if (position !in displayedItems.indices) return
        val playerItems = displayedItems.map(::toPlayerMediaItem)
        mediaController.setMediaItems(playerItems, position, 0L)
        mediaController.prepare()
        mediaController.play()
    }

    private fun playDocument(uri: Uri) {
        if (controller == null) {
            pendingDocument = uri
            return
        }
        try {
            contentResolver.takePersistableUriPermission(
                uri,
                android.content.Intent.FLAG_GRANT_READ_URI_PERMISSION,
            )
        } catch (exception: SecurityException) {
            showToast(getString(R.string.file_open_error))
        }
        val displayName = contentResolver.query(
            uri,
            arrayOf(OpenableColumns.DISPLAY_NAME),
            null,
            null,
            null,
        )?.use { cursor ->
            if (cursor.moveToFirst()) cursor.getString(0) else null
        } ?: uri.lastPathSegment ?: getString(R.string.unknown_media)
        val mediaItem = PlayerMediaItem.Builder()
            .setUri(uri)
            .setMediaMetadata(MediaMetadata.Builder().setTitle(displayName).build())
            .build()
        controller?.apply {
            setMediaItem(mediaItem)
            prepare()
            play()
        }
    }

    private fun toPlayerMediaItem(item: MediaItemModel): PlayerMediaItem =
        PlayerMediaItem.Builder()
            .setUri(item.uri)
            .setMimeType(item.mimeType)
            .setMediaMetadata(MediaMetadata.Builder().setTitle(item.title).build())
            .build()

    private fun showTrackSelector() {
        val mediaController = controller ?: return
        val options = mutableListOf(
            TrackOption(
                label = getString(R.string.subtitle_off),
                action = TrackAction.DISABLE_SUBTITLES,
            ),
        )
        mediaController.currentTracks.groups.forEach { group ->
            if (group.type != C.TRACK_TYPE_AUDIO && group.type != C.TRACK_TYPE_TEXT) {
                return@forEach
            }
            for (trackIndex in 0 until group.length) {
                if (!group.isTrackSupported(trackIndex)) continue
                val format = group.getTrackFormat(trackIndex)
                val trackName = format.label?.takeIf(String::isNotBlank)
                    ?: format.language?.takeIf(String::isNotBlank)
                    ?: format.id?.takeIf(String::isNotBlank)
                    ?: getString(R.string.track_number, trackIndex + 1)
                val isSelected = group.isTrackSelected(trackIndex)
                val activeSuffix = if (isSelected) getString(R.string.track_active_suffix) else ""
                val label = if (group.type == C.TRACK_TYPE_AUDIO) {
                    getString(R.string.track_audio, trackName, activeSuffix)
                } else {
                    getString(R.string.track_subtitle, trackName, activeSuffix)
                }
                options += TrackOption(
                    label = label,
                    trackGroup = group.mediaTrackGroup,
                    trackIndex = trackIndex,
                    trackType = group.type,
                )
            }
        }
        options += TrackOption(
            label = getString(R.string.load_external_subtitle),
            action = TrackAction.OPEN_EXTERNAL_SUBTITLE,
        )

        AlertDialog.Builder(this)
            .setTitle(getString(R.string.select_tracks))
            .setItems(options.map(TrackOption::label).toTypedArray()) { _, selectedIndex ->
                val option = options[selectedIndex]
                when (option.action) {
                    TrackAction.DISABLE_SUBTITLES -> {
                        mediaController.trackSelectionParameters =
                            mediaController.trackSelectionParameters.buildUpon()
                                .clearOverridesOfType(C.TRACK_TYPE_TEXT)
                                .setTrackTypeDisabled(C.TRACK_TYPE_TEXT, true)
                                .build()
                    }
                    TrackAction.OPEN_EXTERNAL_SUBTITLE -> {
                        openSubtitleDocument.launch(
                            arrayOf(
                                "application/x-subrip",
                                "application/x-ssa",
                                "text/plain",
                                "application/octet-stream",
                            ),
                        )
                    }
                    TrackAction.SELECT -> {
                        val trackGroup = option.trackGroup ?: return@setItems
                        mediaController.trackSelectionParameters =
                            mediaController.trackSelectionParameters.buildUpon()
                                .clearOverridesOfType(option.trackType)
                                .setTrackTypeDisabled(option.trackType, false)
                                .setOverrideForType(
                                    TrackSelectionOverride(trackGroup, option.trackIndex),
                                )
                                .build()
                    }
                }
            }
            .setNegativeButton(getString(R.string.close), null)
            .show()
    }

    private fun loadExternalSubtitle(uri: Uri) {
        val mediaController = controller ?: run {
            showToast(getString(R.string.subtitle_load_error))
            return
        }
        val displayName = queryDisplayName(uri)
        val extension = displayName.substringAfterLast('.', "").lowercase(Locale.ROOT)
        val mimeType = when (extension) {
            "srt" -> MimeTypes.APPLICATION_SUBRIP
            "ass" -> MimeTypes.TEXT_SSA
            else -> {
                showToast(getString(R.string.subtitle_file_invalid))
                return
            }
        }
        try {
            contentResolver.takePersistableUriPermission(
                uri,
                android.content.Intent.FLAG_GRANT_READ_URI_PERMISSION,
            )
        } catch (exception: SecurityException) {
            showToast(getString(R.string.subtitle_load_error))
            return
        }

        val mediaItem = mediaController.currentMediaItem
        val mediaItemIndex = mediaController.currentMediaItemIndex
        if (mediaItem == null || mediaItemIndex == C.INDEX_UNSET) {
            showToast(getString(R.string.subtitle_load_error))
            return
        }
        val configuration = PlayerMediaItem.SubtitleConfiguration.Builder(uri)
            .setMimeType(mimeType)
            .setLanguage("und")
            .setLabel(displayName)
            .setSelectionFlags(C.SELECTION_FLAG_DEFAULT)
            .build()
        val updatedMediaItem = mediaItem.buildUpon()
            .setSubtitleConfigurations(listOf(configuration))
            .build()
        mediaController.trackSelectionParameters =
            mediaController.trackSelectionParameters.buildUpon()
                .clearOverridesOfType(C.TRACK_TYPE_TEXT)
                .setTrackTypeDisabled(C.TRACK_TYPE_TEXT, false)
                .build()
        mediaController.replaceMediaItem(mediaItemIndex, updatedMediaItem)
    }

    private fun queryDisplayName(uri: Uri): String =
        contentResolver.query(
            uri,
            arrayOf(OpenableColumns.DISPLAY_NAME),
            null,
            null,
            null,
        )?.use { cursor ->
            if (cursor.moveToFirst()) cursor.getString(0) else null
        } ?: uri.lastPathSegment ?: getString(R.string.unknown_media)

    private fun showMoreOptions(anchor: View) {
        PopupMenu(this, anchor).apply {
            menu.add(0, 1, 0, getString(R.string.more_info_resolution))
            menu.add(0, 2, 1, getString(R.string.equalizer))
            menu.add(0, 3, 2, getString(R.string.sleep_timer))
            setOnMenuItemClickListener { item ->
                when (item.itemId) {
                    1 -> showVideoResolution()
                    2 -> showEqualizer()
                    3 -> showSleepTimerDialog()
                }
                true
            }
            show()
        }
    }

    private fun showVideoResolution() {
        val selectedFormat = controller?.currentTracks?.groups
            ?.firstNotNullOfOrNull { group ->
                if (group.type != C.TRACK_TYPE_VIDEO) {
                    null
                } else {
                    (0 until group.length)
                        .firstOrNull(group::isTrackSelected)
                        ?.let(group::getTrackFormat)
                }
            }
        val resolution = selectedFormat?.let { format ->
            if (format.width > 0 && format.height > 0) {
                buildString {
                    append(format.width)
                    append('x')
                    append(format.height)
                    if (format.frameRate > 0f) {
                        append(" • ")
                        append(String.format(Locale.ROOT, "%.2f fps", format.frameRate))
                    }
                }
            } else {
                null
            }
        }
        AlertDialog.Builder(this)
            .setMessage(
                if (resolution == null) getString(R.string.resolution_unknown)
                else getString(R.string.video_resolution, resolution),
            )
            .setPositiveButton(getString(R.string.close), null)
            .show()
    }

    private fun showPlaybackSpeedPicker() {
        val speeds = floatArrayOf(0.5f, 1f, 1.25f, 1.5f, 2f)
        val currentSpeed = controller?.playbackParameters?.speed ?: 1f
        val selectedIndex = speeds.indices.minByOrNull {
            kotlin.math.abs(speeds[it] - currentSpeed)
        } ?: 1
        AlertDialog.Builder(this)
            .setTitle(getString(R.string.playback_speed))
            .setSingleChoiceItems(
                speeds.map { getString(R.string.speed_value, it.toString()) }.toTypedArray(),
                selectedIndex,
            ) { dialog, index ->
                controller?.setPlaybackSpeed(speeds[index])
                updateSpeedButton()
                dialog.dismiss()
            }
            .setNegativeButton(getString(R.string.close), null)
            .show()
    }

    private fun updateSpeedButton() {
        if (!::playerView.isInitialized) return
        val speed = controller?.playbackParameters?.speed ?: 1f
        playerView.findViewById<Button>(R.id.btn_speed)?.text =
            getString(R.string.speed_value, speed.toString())
    }

    private fun showSleepTimerDialog() {
        val picker = NumberPicker(this).apply {
            minValue = 1
            maxValue = 180
            value = 30
            wrapSelectorWheel = false
            setFormatter { value ->
                resources.getQuantityString(R.plurals.minutes, value, value)
            }
        }
        val content = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(24), dp(8), dp(24), 0)
            addView(
                picker,
                LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT,
                    ViewGroup.LayoutParams.WRAP_CONTENT,
                ),
            )
        }
        AlertDialog.Builder(this)
            .setTitle(getString(R.string.sleep_timer_title))
            .setView(content)
            .setPositiveButton(getString(R.string.start)) { _, _ ->
                val minutes = picker.value
                sleepTimer?.cancel()
                sleepTimer = object : CountDownTimer(minutes * 60_000L, 1_000L) {
                    override fun onTick(millisUntilFinished: Long) = Unit

                    override fun onFinish() {
                        controller?.pause()
                        sleepTimer = null
                        showToast(getString(R.string.sleep_timer_finished))
                    }
                }.start()
                val duration = resources.getQuantityString(R.plurals.minutes, minutes, minutes)
                showToast(getString(R.string.sleep_timer_started, duration))
            }
            .setNeutralButton(getString(R.string.off)) { _, _ ->
                sleepTimer?.cancel()
                sleepTimer = null
                showToast(getString(R.string.sleep_timer_cancelled))
            }
            .setNegativeButton(getString(R.string.close), null)
            .show()
    }

    private fun returnToMediaList() {
        if (isFullscreen) setFullscreen(false)
        controller?.stop()
        controller?.clearMediaItems()
        nowPlaying.text = getString(R.string.now_playing)
        titleText.text = ""
        playerView.hideController()
    }

    private fun setScreenLocked(locked: Boolean) {
        screenLocked = locked
        if (locked) {
            restoreTemporarySpeedBoost()
            pendingTapRunnable?.let(gestureHandler::removeCallbacks)
            pendingTapRunnable = null
            previousTapUpTimeMs = 0L
        }

        playerView.useController = !locked
        unlockButton.visibility = if (locked) View.VISIBLE else View.GONE
        if (locked) {
            gestureHandler.removeCallbacks(hideGestureIndicators)
            gestureHandler.removeCallbacks(hideSeekIndicators)
            gestureOverlay.visibility = View.GONE
            seekLeftIndicator.visibility = View.GONE
            seekRightIndicator.visibility = View.GONE
            speedBoostIndicator.visibility = View.GONE
        } else {
            playerView.showController()
        }
    }

    private fun installControllerInsetsListeners() {
        listOf(controllerTopBar to true, controllerBottomBar to false).forEach { (bar, isTopBar) ->
            val initialPadding = Insets.of(
                bar.paddingLeft,
                bar.paddingTop,
                bar.paddingRight,
                bar.paddingBottom,
            )
            ViewCompat.setOnApplyWindowInsetsListener(bar) { view, windowInsets ->
                val safeInsets = if (isFullscreen) {
                    windowInsets.getInsets(
                        WindowInsetsCompat.Type.displayCutout() or
                            WindowInsetsCompat.Type.systemBars(),
                    )
                } else {
                    Insets.NONE
                }
                view.setPadding(
                    initialPadding.left + safeInsets.left,
                    initialPadding.top + if (isTopBar) safeInsets.top else 0,
                    initialPadding.right + safeInsets.right,
                    initialPadding.bottom + if (isTopBar) 0 else safeInsets.bottom,
                )
                windowInsets
            }
        }
    }

    private fun isInGestureDeadZone(event: MotionEvent): Boolean {
        val deadZone = dp(28).toFloat()
        return event.x <= deadZone ||
            event.x >= playerView.width - deadZone ||
            event.y <= deadZone ||
            event.y >= playerView.height - deadZone
    }

    private fun initializeGestureDetector() {
        gestureDetector = GestureDetector(
            this,
            object : GestureDetector.SimpleOnGestureListener() {
                override fun onDown(event: MotionEvent): Boolean {
                    gestureStartX = event.x
                    gestureStartY = event.y
                    gestureStartPosition = controller?.currentPosition ?: 0L
                    gesturePreviewPosition = gestureStartPosition
                    gestureStartBrightness = window.attributes.screenBrightness
                        .takeIf { it >= 0f } ?: 0.5f
                    gestureStartVolume = audioManager.getStreamVolume(AudioManager.STREAM_MUSIC)
                    gestureMode = GestureMode.NONE
                    gestureWasRecognized = false
                    return true
                }

                override fun onLongPress(event: MotionEvent) {
                    if (screenLocked || !isVideoPlaying()) return
                    val mediaController = controller ?: return
                    if (!isSpeedBoostActive) {
                        previousPlaybackSpeed = mediaController.playbackParameters.speed
                    }
                    mediaController.setPlaybackSpeed(2f)
                    isSpeedBoostActive = true
                    gestureWasRecognized = true
                    gestureOverlay.visibility = View.VISIBLE
                    speedBoostIndicator.visibility = View.VISIBLE
                }

                override fun onScroll(
                    first: MotionEvent?,
                    current: MotionEvent,
                    distanceX: Float,
                    distanceY: Float,
                ): Boolean {
                    if (isSpeedBoostActive || !isVideoPlaying()) return true
                    val deltaX = current.x - gestureStartX
                    val deltaY = current.y - gestureStartY
                    if (gestureMode == GestureMode.NONE) {
                        val touchSlop = ViewConfiguration.get(this@MainActivity).scaledTouchSlop
                        if (kotlin.math.abs(deltaX) < touchSlop &&
                            kotlin.math.abs(deltaY) < touchSlop
                        ) {
                            return true
                        }
                        gestureMode = when {
                            kotlin.math.abs(deltaX) > kotlin.math.abs(deltaY) ->
                                GestureMode.SEEK
                            gestureStartX < playerView.width / 2f ->
                                GestureMode.BRIGHTNESS
                            else -> GestureMode.VOLUME
                        }
                        gestureWasRecognized = true
                        when (gestureMode) {
                            GestureMode.BRIGHTNESS -> brightnessIndicator.visibility = View.VISIBLE
                            GestureMode.VOLUME -> volumeIndicator.visibility = View.VISIBLE
                            GestureMode.SEEK -> seekPreview.visibility = View.VISIBLE
                            GestureMode.NONE -> Unit
                        }
                        gestureOverlay.visibility = View.VISIBLE
                    }
                    when (gestureMode) {
                        GestureMode.BRIGHTNESS -> updateBrightness(deltaY)
                        GestureMode.VOLUME -> updateVolume(deltaY)
                        GestureMode.SEEK -> updateSeekPreview(deltaX)
                        GestureMode.NONE -> Unit
                    }
                    return true
                }

            },
        )
    }

    private fun handleTapRelease(view: View, event: MotionEvent) {
        val viewConfiguration = ViewConfiguration.get(this)
        val doubleTapTimeoutMs = ViewConfiguration.getDoubleTapTimeout().toLong()
        val distanceX = touchDownX - previousTapX
        val distanceY = touchDownY - previousTapY
        val doubleTapSlop = viewConfiguration.scaledDoubleTapSlop.toFloat()
        val elapsedMs = event.eventTime - previousTapUpTimeMs
        val isDoubleTap = previousTapUpTimeMs > 0L &&
            elapsedMs in 0..doubleTapTimeoutMs &&
            distanceX * distanceX + distanceY * distanceY <= doubleTapSlop * doubleTapSlop

        if (isDoubleTap) {
            pendingTapRunnable?.let(gestureHandler::removeCallbacks)
            pendingTapRunnable = null
            previousTapUpTimeMs = 0L
            gestureWasRecognized = true
            handleDoubleTap(touchDownX, event.eventTime)
            return
        }

        pendingTapRunnable?.let { singleTap ->
            gestureHandler.removeCallbacks(singleTap)
            singleTap.run()
        }
        previousTapX = touchDownX
        previousTapY = touchDownY
        previousTapUpTimeMs = event.eventTime
        pendingTapRunnable = Runnable {
            pendingTapRunnable = null
            view.performClick()
        }.also { singleTap ->
            gestureHandler.postDelayed(singleTap, doubleTapTimeoutMs)
        }
    }

    private fun handleDoubleTap(tapX: Float, eventTimeMs: Long) {
        if (screenLocked || !isVideoPlaying()) return
        val width = playerView.width.coerceAtLeast(1).toFloat()
        when {
            tapX < width / 3f -> {
                val seekSeconds = nextSeekIntervalSeconds(direction = -1, eventTimeMs)
                seekRelative(-seekSeconds * 1_000L)
                showSeekIndicator(forward = false, seekSeconds)
            }
            tapX > width * 2f / 3f -> {
                val seekSeconds = nextSeekIntervalSeconds(direction = 1, eventTimeMs)
                seekRelative(seekSeconds * 1_000L)
                showSeekIndicator(forward = true, seekSeconds)
            }
            else -> {
                seekTapDirection = 0
                seekTapCount = 0
                lastSeekTapTimeMs = 0L
                val mediaController = controller ?: return
                if (mediaController.isPlaying) {
                    mediaController.pause()
                } else {
                    mediaController.play()
                }
            }
        }
    }

    private fun nextSeekIntervalSeconds(direction: Int, eventTimeMs: Long): Long {
        val isSameSequence = direction == seekTapDirection &&
            eventTimeMs - lastSeekTapTimeMs in 0..SEEK_TAP_SEQUENCE_TIMEOUT_MS
        seekTapCount = if (isSameSequence) {
            (seekTapCount + 1).coerceAtMost(MAX_SEEK_TAP_COUNT)
        } else {
            1
        }
        seekTapDirection = direction
        lastSeekTapTimeMs = eventTimeMs
        return DOUBLE_TAP_SEEK_MS / 1_000L * seekTapCount
    }

    private fun handlePlayerTouch(event: MotionEvent): Boolean {
        if (screenLocked) return true
        gestureDetector.onTouchEvent(event)
        when (event.actionMasked) {
            MotionEvent.ACTION_UP -> finishGesture(commitSeek = true)
            MotionEvent.ACTION_CANCEL -> finishGesture(commitSeek = false)
        }
        return true
    }

    private fun seekRelative(offsetMs: Long) {
        val mediaController = controller ?: return
        val targetPosition = mediaController.currentPosition + offsetMs
        val duration = mediaController.duration
        val boundedPosition = if (duration > 0L && duration != C.TIME_UNSET) {
            targetPosition.coerceIn(0L, duration)
        } else {
            targetPosition.coerceAtLeast(0L)
        }
        mediaController.seekTo(boundedPosition)
    }

    private fun showSeekIndicator(forward: Boolean, seekSeconds: Long) {
        gestureHandler.removeCallbacks(hideGestureIndicators)
        gestureHandler.removeCallbacks(hideSeekIndicators)
        listOf(seekLeftIndicator, seekRightIndicator).forEach { indicator ->
            indicator.animate().cancel()
            indicator.visibility = View.GONE
            indicator.alpha = 1f
        }
        val indicator = if (forward) seekRightIndicator else seekLeftIndicator
        val sign = if (forward) "+" else "-"
        indicator.text = getString(R.string.seek_indicator_format, sign, seekSeconds)
        gestureOverlay.visibility = View.VISIBLE
        indicator.alpha = 0f
        indicator.visibility = View.VISIBLE
        indicator.animate()
            .alpha(1f)
            .setDuration(SEEK_INDICATOR_FADE_IN_MS)
            .start()
        gestureHandler.postDelayed(hideSeekIndicators, SEEK_INDICATOR_VISIBLE_MS)
    }

    private fun restoreTemporarySpeedBoost() {
        if (!isSpeedBoostActive) return
        controller?.setPlaybackSpeed(previousPlaybackSpeed)
        isSpeedBoostActive = false
        speedBoostIndicator.visibility = View.GONE
        updateGestureOverlayVisibility()
    }

    private fun updateGestureOverlayVisibility() {
        val hasVisibleIndicator = isSpeedBoostActive ||
            brightnessIndicator.visibility == View.VISIBLE ||
            volumeIndicator.visibility == View.VISIBLE ||
            seekPreview.visibility == View.VISIBLE ||
            seekLeftIndicator.visibility == View.VISIBLE ||
            seekRightIndicator.visibility == View.VISIBLE
        gestureOverlay.visibility = if (hasVisibleIndicator) View.VISIBLE else View.GONE
    }

    private fun isVideoPlaying(): Boolean {
        val mediaController = controller ?: return false
        if (mediaController.currentTracks.groups.any { it.type == C.TRACK_TYPE_VIDEO }) {
            return true
        }
        return mediaController.currentMediaItem?.localConfiguration?.mimeType
            ?.startsWith("video/") == true
    }

    private fun updateBrightness(deltaY: Float) {
        val height = playerView.height.coerceAtLeast(1)
        val brightness = (gestureStartBrightness - deltaY / height).coerceIn(0.01f, 1f)
        window.attributes = window.attributes.apply { screenBrightness = brightness }
        updateIndicatorLevel(brightnessBar, brightnessLevel, (brightness * 100).toInt())
    }

    private fun updateVolume(deltaY: Float) {
        val maximum = audioManager.getStreamMaxVolume(AudioManager.STREAM_MUSIC)
        if (maximum <= 0) return
        val height = playerView.height.coerceAtLeast(1)
        val volume = (gestureStartVolume - deltaY / height * maximum)
            .toInt()
            .coerceIn(0, maximum)
        audioManager.setStreamVolume(AudioManager.STREAM_MUSIC, volume, 0)
        updateIndicatorLevel(volumeBar, volumeLevel, volume * 100 / maximum)
        volumePercent.text = getString(R.string.volume_percent, volume * 100 / maximum)
    }

    private fun updateSeekPreview(deltaX: Float) {
        val duration = controller?.duration ?: C.TIME_UNSET
        if (duration <= 0L || duration == C.TIME_UNSET) return
        val width = playerView.width.coerceAtLeast(1)
        val offset = (deltaX / width * 60_000L).toLong()
        gesturePreviewPosition = (gestureStartPosition + offset).coerceIn(0L, duration)
        seekPreview.text = formatPlaybackTime(gesturePreviewPosition)
    }

    private fun finishGesture(commitSeek: Boolean) {
        if (gestureMode == GestureMode.SEEK && commitSeek) {
            controller?.seekTo(gesturePreviewPosition)
        }
        if (gestureMode != GestureMode.NONE) {
            gestureHandler.removeCallbacks(hideGestureIndicators)
            gestureHandler.postDelayed(hideGestureIndicators, 850L)
        }
        gestureMode = GestureMode.NONE
    }

    private fun updateIndicatorLevel(container: FrameLayout, level: View, progress: Int) {
        val barHeight = container.height.takeIf { it > 0 } ?: dp(112)
        val params = level.layoutParams as FrameLayout.LayoutParams
        params.height = (barHeight * progress.coerceIn(0, 100) / 100f)
            .toInt()
            .coerceAtLeast(dp(2))
        level.layoutParams = params
    }

    private fun formatPlaybackTime(positionMs: Long): String {
        val totalSeconds = (positionMs / 1_000L).coerceAtLeast(0L)
        val seconds = totalSeconds % 60L
        val minutes = (totalSeconds / 60L) % 60L
        val hours = totalSeconds / 3_600L
        return if (hours > 0L) {
            String.format(Locale.ROOT, "%d:%02d:%02d", hours, minutes, seconds)
        } else {
            String.format(Locale.ROOT, "%d:%02d", minutes, seconds)
        }
    }

    private fun showEqualizer() {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.P) {
            showToast(getString(R.string.equalizer_unavailable))
            return
        }
        val content = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(20, 8, 20, 8)
        }
        val scrollView = android.widget.ScrollView(this).apply {
            addView(content)
        }
        PlaybackService.EQUALIZER_FREQUENCIES.forEachIndexed { index, frequency ->
            val row = LinearLayout(this).apply {
                gravity = android.view.Gravity.CENTER_VERTICAL
                orientation = LinearLayout.HORIZONTAL
            }
            val frequencyLabel = TextView(this).apply {
                text = if (frequency >= 1_000) "${frequency / 1_000}k" else frequency.toString()
                setTextColor(getColor(android.R.color.white))
                textSize = 12f
                gravity = android.view.Gravity.CENTER
            }
            val seekBar = SeekBar(this).apply {
                max = 24
                progress = equalizerGains[index].toInt() + 12
                contentDescription = "$frequency Hz"
                layoutParams = LinearLayout.LayoutParams(0, 48, 1f)
            }
            row.addView(
                frequencyLabel,
                LinearLayout.LayoutParams(40, LinearLayout.LayoutParams.WRAP_CONTENT),
            )
            row.addView(seekBar)
            content.addView(row)
            seekBar.setOnSeekBarChangeListener(object : SeekBar.OnSeekBarChangeListener {
                override fun onProgressChanged(seekBar: SeekBar?, progress: Int, fromUser: Boolean) = Unit
                override fun onStartTrackingTouch(seekBar: SeekBar?) = Unit
                override fun onStopTrackingTouch(seekBar: SeekBar) {
                    val gain = (seekBar.progress - 12).toFloat()
                    equalizerGains[index] = gain
                    sendEqualizerGain(index, gain)
                }
            })
        }
        AlertDialog.Builder(this)
            .setTitle(getString(R.string.equalizer))
            .setView(scrollView)
            .setNegativeButton(getString(R.string.close), null)
            .setNeutralButton(getString(R.string.equalizer_reset)) { _, _ ->
                PlaybackService.EQUALIZER_FREQUENCIES.indices.forEach { index ->
                    equalizerGains[index] = 0f
                    sendEqualizerGain(index, 0f)
                }
            }
            .show()
    }

    private fun toggleFullscreen(fullscreen: Boolean = !isFullscreen) {
        setFullscreen(fullscreen)
    }

    private fun setFullscreen(fullscreen: Boolean) {
        isFullscreen = fullscreen
        fullscreenBackCallback.isEnabled = fullscreen
        playerView.setFullscreenButtonState(fullscreen)

        topBar.visibility = if (fullscreen) View.GONE else View.VISIBLE
        nowPlaying.visibility = if (fullscreen) View.GONE else View.VISIBLE
        playerDivider.visibility = if (fullscreen) View.GONE else View.VISIBLE
        mediaTabs.visibility = if (fullscreen) View.GONE else View.VISIBLE
        emptyState.visibility = if (fullscreen) View.GONE else {
            if (displayedItems.isEmpty()) View.VISIBLE else View.GONE
        }
        mediaList.visibility = if (fullscreen) View.GONE else View.VISIBLE

        rootContent.setPadding(
            if (fullscreen) 0 else dp(14),
            if (fullscreen) 0 else dp(8),
            if (fullscreen) 0 else dp(14),
            0,
        )
        playerContainer.layoutParams = LinearLayout.LayoutParams(
            ViewGroup.LayoutParams.MATCH_PARENT,
            if (fullscreen) ViewGroup.LayoutParams.MATCH_PARENT else dp(190),
        ).apply {
            topMargin = if (fullscreen) 0 else dp(4)
        }
        playerView.layoutParams = FrameLayout.LayoutParams(
            ViewGroup.LayoutParams.MATCH_PARENT,
            ViewGroup.LayoutParams.MATCH_PARENT,
        )

        requestedOrientation = if (fullscreen) {
            ActivityInfo.SCREEN_ORIENTATION_SENSOR_LANDSCAPE
        } else {
            ActivityInfo.SCREEN_ORIENTATION_UNSPECIFIED
        }

        val insetsController = WindowCompat.getInsetsController(window, window.decorView)
        insetsController.systemBarsBehavior =
            WindowInsetsControllerCompat.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
        if (fullscreen) {
            insetsController.hide(WindowInsetsCompat.Type.systemBars())
        } else {
            insetsController.show(WindowInsetsCompat.Type.systemBars())
        }
        ViewCompat.requestApplyInsets(rootContent)
        ViewCompat.requestApplyInsets(controllerTopBar)
        ViewCompat.requestApplyInsets(controllerBottomBar)
    }

    private fun toggleAspectRatio() {
        aspectRatioMode = when (aspectRatioMode) {
            AspectRatioFrameLayout.RESIZE_MODE_FIT -> AspectRatioFrameLayout.RESIZE_MODE_ZOOM
            AspectRatioFrameLayout.RESIZE_MODE_ZOOM -> AspectRatioFrameLayout.RESIZE_MODE_FILL
            else -> AspectRatioFrameLayout.RESIZE_MODE_FIT
        }
        playerView.resizeMode = aspectRatioMode
        updateAspectRatioButton()
    }

    private fun updateAspectRatioButton() {
        val modeLabel = getString(
            when (aspectRatioMode) {
                AspectRatioFrameLayout.RESIZE_MODE_FIT -> R.string.aspect_fit
                AspectRatioFrameLayout.RESIZE_MODE_ZOOM -> R.string.aspect_zoom
                else -> R.string.aspect_fill
            },
        )
        aspectRatioButton.text = modeLabel
        aspectRatioButton.contentDescription = getString(R.string.aspect_ratio, modeLabel)
    }

    private fun dp(value: Int): Int =
        (value * resources.displayMetrics.density).toInt()

    private fun sendEqualizerGain(index: Int, gainDb: Float) {
        val mediaController = controller ?: return
        val command = SessionCommand(PlaybackService.ACTION_SET_EQUALIZER_BAND, Bundle.EMPTY)
        val future = mediaController.sendCustomCommand(
            command,
            bundleOf(
                PlaybackService.KEY_BAND_INDEX to index,
                PlaybackService.KEY_BAND_GAIN to gainDb,
            ),
        )
        future.addListener(
            {
                try {
                    val result = future.get()
                    if (result.resultCode != androidx.media3.session.SessionResult.RESULT_SUCCESS) {
                        showToast(getString(R.string.equalizer_unavailable))
                    }
                } catch (exception: ExecutionException) {
                    showToast(getString(R.string.equalizer_unavailable))
                } catch (exception: InterruptedException) {
                    Thread.currentThread().interrupt()
                    showToast(getString(R.string.equalizer_unavailable))
                }
            },
            ContextCompat.getMainExecutor(this),
        )
    }

    private fun showEmptyState(message: String) {
        scanError = message
        mediaItems = emptyList()
        displayedItems = emptyList()
        mediaAdapter.submitList(emptyList())
        emptyState.text = message
        emptyState.visibility = View.VISIBLE
    }

    private fun renderSelectedMedia() {
        val showVideos = mediaTabs.selectedTabPosition == 1
        displayedItems = mediaItems.filter { it.isVideo == showVideos }
        mediaAdapter.submitList(displayedItems)
        emptyState.text = scanError ?: getString(
            if (showVideos) R.string.no_video else R.string.no_audio,
        )
        emptyState.visibility = if (displayedItems.isEmpty()) View.VISIBLE else View.GONE
    }

    private fun showToast(message: String) {
        Toast.makeText(this, message, Toast.LENGTH_SHORT).show()
    }
}
