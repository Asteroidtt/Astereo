package com.example.mplayer

import android.Manifest
import android.content.ComponentName
import android.content.ContentUris
import android.content.Context
import android.content.Intent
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
import android.widget.EditText
import android.widget.FrameLayout
import android.widget.ImageButton
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.NumberPicker
import android.widget.ProgressBar
import android.widget.SeekBar
import android.widget.TextView
import android.widget.Toast
import androidx.activity.result.contract.ActivityResultContracts
import androidx.activity.OnBackPressedCallback
import androidx.appcompat.app.AlertDialog
import androidx.appcompat.app.AppCompatActivity
import androidx.core.content.ContextCompat
import androidx.core.graphics.Insets
import androidx.core.view.ViewCompat
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.WindowInsetsControllerCompat
import androidx.core.widget.doAfterTextChanged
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
import androidx.media3.session.SessionToken
import androidx.media3.ui.AspectRatioFrameLayout
import androidx.recyclerview.widget.GridLayoutManager
import androidx.recyclerview.widget.RecyclerView
import com.google.android.material.bottomsheet.BottomSheetDialog
import com.google.android.material.card.MaterialCardView
import com.google.android.material.snackbar.Snackbar
import com.google.android.material.dialog.MaterialAlertDialogBuilder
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
        const val TAB_FOLDER = 3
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

    private data class ResolvedMediaMetadata(
        val title: String,
        val mimeType: String?,
        val isVideo: Boolean,
        val artworkData: ByteArray?,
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

    private lateinit var appRoot: FrameLayout
    private lateinit var rootContent: LinearLayout
    private lateinit var topBar: View
    private lateinit var playerContainer: FrameLayout
    private lateinit var playerView: androidx.media3.ui.PlayerView
    private lateinit var audioPlayerScreen: FrameLayout
    private lateinit var audioPlayerContent: LinearLayout
    private lateinit var audioCoverCard: MaterialCardView
    private lateinit var audioCoverView: ImageView
    private lateinit var audioPlayerTitle: TextView
    private lateinit var audioPlayerArtist: TextView
    private lateinit var audioPlayerFormat: TextView
    private lateinit var audioPlayerPosition: TextView
    private lateinit var audioPlayerDuration: TextView
    private lateinit var audioPlayerNextTrack: TextView
    private lateinit var audioPlayerSeek: SeekBar
    private lateinit var audioPlayerToggle: ImageButton
    private lateinit var miniPlayer: MaterialCardView
    private lateinit var miniPlayerArt: ImageView
    private lateinit var miniPlayerTitle: TextView
    private lateinit var miniPlayerArtist: TextView
    private lateinit var miniPlayerProgress: ProgressBar
    private lateinit var miniPlayerToggle: ImageButton
    private lateinit var playAllFoldersButton: View
    private lateinit var mainTitle: TextView
    private lateinit var mainSubtitle: TextView
    private lateinit var mediaSectionTitle: TextView
    private lateinit var nowPlaying: TextView
    private lateinit var audioInfo: TextView
    private lateinit var playerDivider: View
    private lateinit var emptyState: TextView
    private lateinit var resumeCard: View
    private lateinit var resumeArt: ImageView
    private lateinit var resumeMediaTitle: TextView
    private lateinit var resumePosition: TextView
    private lateinit var resumeProgress: android.widget.ProgressBar
    private lateinit var openFileFab: ImageButton
    private lateinit var controllerTopBar: View
    private lateinit var controllerBottomBar: View
    private lateinit var mediaAdapter: MediaAdapter
    private lateinit var mediaTabs: TabLayout
    private lateinit var mediaList: RecyclerView
    private lateinit var mediaSearchContainer: View
    private lateinit var mediaSearch: EditText
    private lateinit var clearSearchButton: ImageButton
    private lateinit var folderToolbar: View
    private lateinit var currentFolderTitle: TextView
    private lateinit var aspectRatioButton: ImageButton
    private lateinit var titleText: TextView
    private lateinit var videoSubtitleText: TextView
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
                    .scaleX(0.9f)
                    .scaleY(0.9f)
                    .setDuration(SEEK_INDICATOR_FADE_OUT_MS)
                    .withEndAction {
                        indicator.visibility = View.GONE
                        indicator.alpha = 1f
                        indicator.scaleX = 1f
                        indicator.scaleY = 1f
                        updateGestureOverlayVisibility()
                    }
                    .start()
            }
        }
    }
    private var allMediaList: List<MediaItemModel> = emptyList()
    private var searchQuery = ""
    private var displayedItems: List<MediaItemModel> = emptyList()
    private var filteredFolderList: List<MediaFolderModel> = emptyList()
    private var currentFolderMediaList: List<MediaItemModel> = emptyList()
    private var currentFolder: MediaFolderModel? = null
    private var isInsideFolderView = false
    private var scanError: String? = null
    private var controller: MediaController? = null
    private var controllerFuture: ListenableFuture<MediaController>? = null
    private var pendingDocument: Uri? = null
    private var playbackRequestId = 0
    private var artworkMetadataRequestKey: String? = null
    private var audioCoverLoadKey: String? = null
    private var resumeArtworkUri: String? = null
    private var isFullscreen = false
    private var isAudioPlayerOpen = false
    private var miniArtworkUri: String? = null
    private var bottomSystemInset = 0
    private var aspectRatioMode = AspectRatioFrameLayout.RESIZE_MODE_FIT
    private val playbackProgressStore by lazy {
        PlaybackProgressStore(this)
    }
    private val preferences by lazy {
        getSharedPreferences(PREFERENCES_NAME, MODE_PRIVATE)
    }
    private lateinit var fullscreenBackCallback: OnBackPressedCallback
    private val audioProgressTicker = object : Runnable {
        override fun run() {
            if (!::audioPlayerScreen.isInitialized ||
                audioPlayerScreen.visibility != View.VISIBLE
            ) return
            updateAudioPlayerProgress()
            gestureHandler.postDelayed(this, 500L)
        }
    }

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
        appRoot = findViewById(R.id.app_root)
        appRoot.background = GalaxyBackgroundDrawable()
        rootContent = findViewById(R.id.main_content)
        appRoot.post { applyResponsiveLayout() }
        audioPlayerScreen = findViewById(R.id.audio_player_screen)
        audioPlayerContent = findViewById(R.id.audio_player_content)
        audioPlayerTitle = findViewById(R.id.audio_player_title)
        audioPlayerArtist = findViewById(R.id.audio_player_artist)
        audioPlayerFormat = findViewById(R.id.audio_player_format)
        audioPlayerPosition = findViewById(R.id.audio_player_position)
        audioPlayerDuration = findViewById(R.id.audio_player_duration)
        audioPlayerNextTrack = findViewById(R.id.audio_player_next_track)
        audioPlayerSeek = findViewById(R.id.audio_player_seek)
        audioPlayerToggle = findViewById(R.id.audio_player_toggle)
        miniPlayer = findViewById(R.id.mini_player)
        miniPlayerArt = findViewById(R.id.mini_player_art)
        miniPlayerTitle = findViewById(R.id.mini_player_title)
        miniPlayerArtist = findViewById(R.id.mini_player_artist)
        miniPlayerProgress = findViewById(R.id.mini_player_progress)
        miniPlayerToggle = findViewById(R.id.mini_player_toggle)
        mainSubtitle = findViewById(R.id.main_subtitle)
        mainTitle = findViewById(R.id.main_title)
        mediaSectionTitle = findViewById(R.id.media_section_title)
        topBar = findViewById(R.id.top_bar)
        playerContainer = findViewById(R.id.player_container)
        playerView = findViewById(R.id.player_view)
        playerView.setControllerShowTimeoutMs(3_000)
        playerView.setControllerHideOnTouch(true)
        initializeAudioCover()
        controllerTopBar = requireNotNull(playerView.findViewById(R.id.exo_top_bar))
        controllerBottomBar = requireNotNull(playerView.findViewById(R.id.exo_bottom_bar))
        nowPlaying = findViewById(R.id.now_playing)
        audioInfo = findViewById(R.id.audio_info)
        playerDivider = findViewById(R.id.player_divider)
        emptyState = findViewById(R.id.empty_state)
        resumeCard = findViewById(R.id.resume_card)
        resumeArt = findViewById(R.id.resume_art)
        resumeMediaTitle = findViewById(R.id.resume_media_title)
        resumePosition = findViewById(R.id.resume_position)
        resumeProgress = findViewById(R.id.resume_progress)
        openFileFab = findViewById(R.id.fabOpenFile)
        playAllFoldersButton = findViewById(R.id.btn_play_all_folders)
        mediaTabs = findViewById(R.id.media_tabs)
        mediaList = findViewById(R.id.media_list)
        mediaSearchContainer = findViewById(R.id.media_search_container)
        mediaSearch = findViewById(R.id.media_search)
        clearSearchButton = findViewById(R.id.clear_search)
        findViewById<View>(R.id.audio_player_back).setOnClickListener {
            hideAudioPlayerScreen()
        }
        findViewById<View>(R.id.audio_player_more).setOnClickListener {
            showMoreOptions()
        }
        findViewById<View>(R.id.audio_player_previous).setOnClickListener {
            controller?.seekToPreviousMediaItem()
        }
        findViewById<View>(R.id.audio_player_next).setOnClickListener {
            controller?.seekToNextMediaItem()
        }
        findViewById<View>(R.id.audio_player_peq).setOnClickListener { showEqualizer() }
        findViewById<View>(R.id.audio_player_timer).setOnClickListener {
            showSleepTimerDialog()
        }
        findViewById<View>(R.id.audio_player_open).setOnClickListener {
            openDocument.launch(arrayOf("audio/*"))
        }
        audioPlayerToggle.setOnClickListener { togglePlayback() }
        miniPlayer.setOnClickListener { showAudioPlayerScreen() }
        miniPlayerToggle.setOnClickListener { togglePlayback() }
        findViewById<View>(R.id.mini_player_next).setOnClickListener {
            controller?.seekToNextMediaItem()
        }
        findViewById<View>(R.id.btn_search).setOnClickListener {
            val opening = mediaSearchContainer.visibility != View.VISIBLE
            mediaSearchContainer.visibility = if (opening) View.VISIBLE else View.GONE
            if (!opening && !mediaSearch.text.isNullOrEmpty()) mediaSearch.text?.clear()
        }
        audioPlayerSeek.setOnSeekBarChangeListener(object : SeekBar.OnSeekBarChangeListener {
            override fun onProgressChanged(seekBar: SeekBar?, progress: Int, fromUser: Boolean) {
                if (!fromUser) return
                val duration = controller?.duration ?: return
                if (duration > 0L && duration != C.TIME_UNSET) {
                    audioPlayerPosition.text = formatPlaybackTime(duration * progress / 1_000L)
                }
            }

            override fun onStartTrackingTouch(seekBar: SeekBar?) = Unit

            override fun onStopTrackingTouch(seekBar: SeekBar?) {
                val duration = controller?.duration ?: return
                if (duration > 0L && duration != C.TIME_UNSET) {
                    controller?.seekTo(duration * (seekBar?.progress ?: 0) / 1_000L)
                }
            }
        })
        folderToolbar = findViewById(R.id.folder_toolbar)
        currentFolderTitle = findViewById(R.id.current_folder_title)
        updateResumeCard()
        findViewById<View>(R.id.resume_button).setOnClickListener {
            resumeLastPlayback()
        }
        aspectRatioButton = playerView.findViewById(R.id.btn_aspect_ratio)
        titleText = playerView.findViewById(R.id.tv_video_title)
        videoSubtitleText = playerView.findViewById(R.id.tv_video_subtitle)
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
        mediaAdapter = MediaAdapter(::playMediaAt, ::openFolderAt)
        mediaAdapter.updateProgress(playbackProgressStore.getAllProgress(), notify = false)
        aspectRatioButton.setOnClickListener { toggleAspectRatio() }
        playerView.setFullscreenButtonClickListener { fullscreen -> toggleFullscreen(fullscreen) }
        updateAspectRatioButton()
        playerView.findViewById<View>(R.id.btn_back).setOnClickListener { returnToMediaList() }
        playerView.findViewById<View>(R.id.btn_track_selector)
            .setOnClickListener { showTrackSelector() }
        playerView.findViewById<View>(R.id.btn_more_options)
            .setOnClickListener { showMoreOptions() }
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
                when {
                    isAudioPlayerOpen -> hideAudioPlayerScreen()
                    isFullscreen -> toggleFullscreen()
                    isInsideFolderView -> requestExitFolderView()
                }
            }
        }
        onBackPressedDispatcher.addCallback(this, fullscreenBackCallback)

        WindowCompat.setDecorFitsSystemWindows(window, false)
        WindowCompat.getInsetsController(window, window.decorView).apply {
            isAppearanceLightStatusBars = false
            isAppearanceLightNavigationBars = false
        }
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            window.isNavigationBarContrastEnforced = false
        }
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
            val horizontalPadding = if (isFullscreen) 0 else {
                resources.getDimensionPixelSize(R.dimen.main_horizontal_padding)
            }
            val topPadding = if (isFullscreen) 0 else {
                resources.getDimensionPixelSize(R.dimen.main_top_padding)
            }
            bottomSystemInset = safeInsets.bottom
            view.setPadding(
                horizontalPadding + safeInsets.left,
                topPadding + safeInsets.top,
                horizontalPadding + safeInsets.right,
                0,
            )
            updateFolderControls()
            windowInsets
        }

        mediaTabs.addTab(mediaTabs.newTab().setText(R.string.media_all))
        mediaTabs.addTab(mediaTabs.newTab().setText(R.string.audio))
        mediaTabs.addTab(mediaTabs.newTab().setText(R.string.video))
        mediaTabs.addTab(mediaTabs.newTab().setText(R.string.folder))
        mediaTabs.addOnTabSelectedListener(object : TabLayout.OnTabSelectedListener {
            override fun onTabSelected(tab: TabLayout.Tab) {
                if (isInsideFolderView && tab.position != TAB_FOLDER) {
                    mediaTabs.getTabAt(TAB_FOLDER)?.select()
                    return
                }
                updateMainHeader()
                renderSelectedMedia()
            }

            override fun onTabUnselected(tab: TabLayout.Tab) = Unit

            override fun onTabReselected(tab: TabLayout.Tab) = Unit
        })

        mediaList.apply {
            layoutManager = GridLayoutManager(this@MainActivity, 1)
            adapter = mediaAdapter
        }
        mediaSearch.doAfterTextChanged { editable ->
            searchQuery = editable?.toString().orEmpty()
            clearSearchButton.visibility =
                if (searchQuery.isEmpty()) View.GONE else View.VISIBLE
            renderSelectedMedia()
        }
        clearSearchButton.setOnClickListener {
            mediaSearch.text?.clear()
        }
        findViewById<View>(R.id.folder_back_button).setOnClickListener {
            requestExitFolderView()
        }
        findViewById<View>(R.id.play_folder_button).setOnClickListener {
            playFolderAt(0)
        }
        openFileFab.setOnClickListener {
            if (isInsideFolderView) {
                requestExitFolderView()
            } else {
                openDocument.launch(arrayOf("audio/*", "video/*"))
            }
        }
        findViewById<View>(R.id.settings).setOnClickListener {
            startActivity(Intent(this, SettingsActivity::class.java))
        }
        playAllFoldersButton.setOnClickListener {
            if (allMediaList.isNotEmpty()) playMediaQueue(allMediaList, 0)
        }
        audioPlayerScreen.setOnClickListener { }
        ViewCompat.requestApplyInsets(rootContent)
        ViewCompat.setOnApplyWindowInsetsListener(audioPlayerContent) { view, windowInsets ->
            val safeInsets = windowInsets.getInsets(
                WindowInsetsCompat.Type.systemBars() or
                    WindowInsetsCompat.Type.displayCutout(),
            )
            view.setPadding(
                dp(22) + safeInsets.left,
                dp(8) + safeInsets.top,
                dp(22) + safeInsets.right,
                dp(12) + safeInsets.bottom,
            )
            windowInsets
        }
        ViewCompat.requestApplyInsets(audioPlayerScreen)
        updateFolderControls()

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

    override fun onPause() {
        saveLastPlayback()
        saveCurrentMediaProgress()
        super.onPause()
    }

    override fun onResume() {
        super.onResume()
        if (::resumeCard.isInitialized) updateResumeCard()
        refreshMediaProgress()
        if (::audioInfo.isInitialized) {
            updateAudioPlayerMetadata(controller?.currentMediaItem)
        }
    }

    override fun onStop() {
        saveLastPlayback()
        saveCurrentMediaProgress()
        super.onStop()
    }

    override fun onConfigurationChanged(newConfig: Configuration) {
        super.onConfigurationChanged(newConfig)
        applyResponsiveLayout()
        appRoot.post { applyResponsiveLayout() }
        rootContent.requestLayout()
        playerContainer.requestLayout()
        playerView.requestLayout()
        ViewCompat.requestApplyInsets(rootContent)
    }

    private fun applyResponsiveLayout() {
        if (!::appRoot.isInitialized || !::rootContent.isInitialized) return
        val availableWidth = appRoot.width
        if (availableWidth > 0) {
            val maxContentWidth = resources.getDimensionPixelSize(R.dimen.main_content_max_width)
            val contentWidth = if (isFullscreen) availableWidth else {
                minOf(availableWidth, maxContentWidth)
            }
            val contentParams = rootContent.layoutParams as FrameLayout.LayoutParams
            contentParams.width = contentWidth
            contentParams.gravity =
                android.view.Gravity.TOP or android.view.Gravity.CENTER_HORIZONTAL
            rootContent.layoutParams = contentParams
            (miniPlayer.layoutParams as? FrameLayout.LayoutParams)?.let { params ->
                params.width = minOf(availableWidth - dp(28), contentWidth)
                params.gravity = android.view.Gravity.BOTTOM or
                    android.view.Gravity.CENTER_HORIZONTAL
                miniPlayer.layoutParams = params
            }
        }
        topBar.layoutParams = topBar.layoutParams.apply {
            height = resources.getDimensionPixelSize(R.dimen.top_bar_height)
        }
        playerContainer.layoutParams = (playerContainer.layoutParams as LinearLayout.LayoutParams)
            .apply {
                if (!isFullscreen) {
                    height = resources.getDimensionPixelSize(R.dimen.player_height)
                    topMargin = resources.getDimensionPixelSize(R.dimen.player_top_margin)
                }
            }
        if (::audioCoverCard.isInitialized) {
            val coverSize = resources.getDimensionPixelSize(R.dimen.audio_cover_size)
            audioCoverCard.layoutParams = (audioCoverCard.layoutParams as FrameLayout.LayoutParams)
                .apply {
                    width = coverSize
                    height = coverSize
                }
        }
        mediaSearchContainer.layoutParams =
            (mediaSearchContainer.layoutParams as LinearLayout.LayoutParams).apply {
                height = resources.getDimensionPixelSize(R.dimen.search_bar_height)
                topMargin = resources.getDimensionPixelSize(R.dimen.search_top_margin)
            }
    }

    private fun initializeAudioCover() {
        audioCoverCard = layoutInflater.inflate(
            R.layout.view_audio_cover,
            findViewById(R.id.audio_artwork_container),
            false,
        ) as MaterialCardView
        audioCoverView = audioCoverCard.findViewById(R.id.ivAudioCover)
        val coverSize = resources.getDimensionPixelSize(R.dimen.audio_cover_size)
        findViewById<FrameLayout>(R.id.audio_artwork_container).addView(
            audioCoverCard,
            FrameLayout.LayoutParams(coverSize, coverSize, android.view.Gravity.CENTER),
        )
    }

    private fun updateAudioCover(mediaItem: PlayerMediaItem?) {
        val uri = mediaItem?.localConfiguration?.uri
        val mimeType = mediaItem?.localConfiguration?.mimeType
        val mediaModel = allMediaList.firstOrNull { it.uri == uri }
        val hasVideoTrack = controller?.currentTracks?.groups
            ?.any { it.type == C.TRACK_TYPE_VIDEO } == true
        val isVideo = mediaModel?.isVideo == true ||
            mimeType?.startsWith("video/") == true ||
            hasVideoTrack
        val isAudio = uri != null && !isVideo
        updateAudioPlayerMetadata(mediaItem, mediaModel, isVideo)
        if (uri == null || isVideo) {
            if (isVideo) updateVideoSubtitle(mediaItem, mediaModel)
            audioCoverLoadKey = null
            audioCoverCard.visibility = View.GONE
            audioCoverView.setImageDrawable(null)
            miniArtworkUri = null
            if (isAudioPlayerOpen) hideAudioPlayerScreen()
            miniPlayer.visibility = View.GONE
            playerContainer.visibility = if (isVideo) View.VISIBLE else View.GONE
            applyResponsiveLayout()
            updateFolderControls()
            return
        }

        playerContainer.visibility = View.GONE
        audioPlayerScreen.visibility =
            if (isAudioPlayerOpen) View.VISIBLE else View.GONE
        rootContent.visibility = if (isAudioPlayerOpen) View.GONE else View.VISIBLE
        val key = uri.toString()
        if (audioCoverLoadKey == key && audioCoverCard.visibility == View.VISIBLE) return
        audioCoverLoadKey = key
        audioCoverCard.visibility = View.VISIBLE
        audioCoverView.setImageResource(R.drawable.ic_orbit_planet)
        updateMiniPlayer()
        updateAudioPlayerScreen()
        applyResponsiveLayout()
        lifecycleScope.launch {
            val bitmap = withContext(Dispatchers.IO) {
                val targetSize = resources.getDimensionPixelSize(R.dimen.audio_cover_size)
                MediaArtworkLoader.loadArtworkBitmap(this@MainActivity, uri, targetSize)
            }
            if (audioCoverLoadKey != key || isDestroyed) {
                bitmap?.recycle()
                return@launch
            }
            if (bitmap == null) {
                audioCoverView.setImageResource(R.drawable.ic_orbit_planet)
            } else {
                audioCoverView.imageTintList = null
                audioCoverView.setImageBitmap(bitmap)
            }
        }
    }

    private fun updateAudioPlayerMetadata(
        mediaItem: PlayerMediaItem?,
        mediaModel: MediaItemModel? = allMediaList.firstOrNull {
            it.uri == mediaItem?.localConfiguration?.uri
        },
        isVideo: Boolean = mediaModel?.isVideo == true ||
            mediaItem?.localConfiguration?.mimeType?.startsWith("video/") == true ||
            controller?.currentTracks?.groups?.any { it.type == C.TRACK_TYPE_VIDEO } == true,
    ) {
        val isAudio = mediaItem?.localConfiguration?.uri != null && !isVideo
        audioInfo.visibility = if (isAudio) View.VISIBLE else View.GONE
        nowPlaying.gravity = if (isAudio) {
            android.view.Gravity.CENTER
        } else {
            android.view.Gravity.CENTER_VERTICAL
        }
        nowPlaying.textSize = if (isAudio) 18f else 16f
        nowPlaying.ellipsize = if (isAudio) {
            android.text.TextUtils.TruncateAt.MARQUEE
        } else {
            android.text.TextUtils.TruncateAt.END
        }
        nowPlaying.isSelected = isAudio
        if (!isAudio) return

        val artist = mediaItem?.mediaMetadata?.artist?.toString()?.takeIf(String::isNotBlank)
        val format = mediaModel?.fileType?.takeIf(String::isNotBlank)
            ?: mediaItem?.localConfiguration?.mimeType
                ?.substringAfter('/')?.uppercase(Locale.ROOT)
            ?: getString(R.string.audio)
        val modeKeys = arrayOf(
            CHANNEL_MODE_STEREO,
            CHANNEL_MODE_MONO,
            CHANNEL_MODE_SWAP,
            CHANNEL_MODE_LEFT_ONLY,
            CHANNEL_MODE_RIGHT_ONLY,
        )
        val modes = resources.getStringArray(R.array.audio_channel_modes)
        val savedMode = preferences.getString(PREF_AUDIO_CHANNEL_MODE, CHANNEL_MODE_STEREO)
        val modeIndex = modeKeys.indexOf(savedMode).coerceAtLeast(0)
        val artistOrFormat = listOfNotNull(artist, format).distinct().joinToString(" / ")
        audioInfo.text = getString(
            R.string.audio_info_format,
            artistOrFormat,
            modes[modeIndex],
        )
        updateAudioPlayerScreen()
        updateMiniPlayer()
    }

    private fun updateVideoSubtitle(
        mediaItem: PlayerMediaItem?,
        mediaModel: MediaItemModel? = allMediaList.firstOrNull {
            it.uri == mediaItem?.localConfiguration?.uri
        },
    ) {
        if (!::videoSubtitleText.isInitialized) return
        val fileType = mediaModel?.fileType?.takeIf(String::isNotBlank)
            ?: mediaItem?.localConfiguration?.mimeType?.substringAfter('/')
                ?.uppercase(Locale.ROOT)
        val duration = controller?.duration?.takeIf { it > 0L && it != C.TIME_UNSET }
            ?: mediaModel?.durationMs?.takeIf { it > 0L }
        videoSubtitleText.text = listOfNotNull(
            fileType,
            duration?.let(::formatPlaybackTime),
        ).joinToString(" • ")
    }

    private fun showAudioPlayerScreen() {
        val mediaItem = controller?.currentMediaItem ?: return
        if (mediaItem.localConfiguration?.uri == null || isVideoPlaying()) return
        isAudioPlayerOpen = true
        audioPlayerScreen.visibility = View.VISIBLE
        rootContent.visibility = View.GONE
        playerView.hideController()
        updateAudioPlayerScreen()
        updateMiniPlayer()
        gestureHandler.removeCallbacks(audioProgressTicker)
        gestureHandler.post(audioProgressTicker)
        updateFolderControls()
    }

    private fun hideAudioPlayerScreen() {
        if (!::audioPlayerScreen.isInitialized) return
        isAudioPlayerOpen = false
        audioPlayerScreen.visibility = View.GONE
        rootContent.visibility = View.VISIBLE
        gestureHandler.removeCallbacks(audioProgressTicker)
        updateMiniPlayer()
        updateFolderControls()
    }

    private fun togglePlayback() {
        val mediaController = controller ?: return
        if (mediaController.isPlaying) mediaController.pause() else mediaController.play()
        updateAudioPlayerScreen()
        updateMiniPlayer()
    }

    private fun updateAudioPlayerScreen() {
        val mediaController = controller ?: return
        val mediaItem = mediaController.currentMediaItem ?: return
        val uri = mediaItem.localConfiguration?.uri ?: return
        if (isVideoPlaying()) return

        val model = allMediaList.firstOrNull { it.uri == uri }
        val title = mediaItem.mediaMetadata.title?.toString()
            ?.takeIf(String::isNotBlank) ?: model?.title ?: getString(R.string.unknown_media)
        val artist = mediaItem.mediaMetadata.artist?.toString()
            ?.takeIf(String::isNotBlank) ?: getString(R.string.unknown_artist)
        val format = model?.fileType?.takeIf(String::isNotBlank)
            ?: mediaItem.localConfiguration?.mimeType?.substringAfter('/')?.uppercase(Locale.ROOT)
            ?: getString(R.string.audio)
        audioPlayerTitle.text = title
        audioPlayerArtist.text = artist
        audioPlayerFormat.text = format
        audioPlayerToggle.setImageResource(
            if (mediaController.isPlaying) {
                R.drawable.ic_pause
            } else {
                R.drawable.ic_play
            },
        )
        val nextIndex = mediaController.currentMediaItemIndex + 1
        audioPlayerNextTrack.apply {
            if (nextIndex in 0 until mediaController.mediaItemCount) {
                val nextTitle = mediaController.getMediaItemAt(nextIndex).mediaMetadata.title
                    ?.toString()
                    ?.takeIf(String::isNotBlank)
                    ?: getString(R.string.unknown_media)
                text = getString(R.string.next_track_format, nextTitle)
                visibility = View.VISIBLE
            } else {
                visibility = View.GONE
            }
        }
        updateAudioPlayerProgress()
    }

    private fun updateAudioPlayerProgress() {
        val mediaController = controller ?: return
        val duration = mediaController.duration
        val position = mediaController.currentPosition.coerceAtLeast(0L)
        val validDuration = duration > 0L && duration != C.TIME_UNSET
        audioPlayerPosition.text = formatPlaybackTime(position)
        audioPlayerDuration.text =
            if (validDuration) formatPlaybackTime(duration) else "--:--"
        audioPlayerSeek.progress = if (validDuration) {
            ((position.toDouble() / duration.toDouble()) * audioPlayerSeek.max)
                .toInt().coerceIn(0, audioPlayerSeek.max)
        } else {
            0
        }
        miniPlayerProgress.progress = if (validDuration) {
            ((position.toDouble() / duration.toDouble()) * miniPlayerProgress.max)
                .toInt().coerceIn(0, miniPlayerProgress.max)
        } else {
            0
        }
    }

    private fun updateMiniPlayer() {
        if (!::miniPlayer.isInitialized || !::audioPlayerScreen.isInitialized) return
        val mediaController = controller
        val mediaItem = mediaController?.currentMediaItem
        val uri = mediaItem?.localConfiguration?.uri
        if (mediaController == null || mediaItem == null || uri == null || isVideoPlaying()) {
            miniPlayer.visibility = View.GONE
            miniArtworkUri = null
            updateFolderControls()
            return
        }

        val model = allMediaList.firstOrNull { it.uri == uri }
        miniPlayerTitle.text = mediaItem.mediaMetadata.title?.toString()
            ?.takeIf(String::isNotBlank) ?: model?.title ?: getString(R.string.unknown_media)
        miniPlayerArtist.text = mediaItem.mediaMetadata.artist?.toString()
            ?.takeIf(String::isNotBlank) ?: getString(R.string.unknown_artist)
        miniPlayer.visibility = if (isAudioPlayerOpen) View.GONE else View.VISIBLE
        miniPlayerToggle.setImageResource(
            if (mediaController.isPlaying) {
                R.drawable.ic_pause
            } else {
                R.drawable.ic_play
            },
        )
        updateAudioPlayerProgress()
        val key = uri.toString()
        if (miniArtworkUri != key) {
            miniArtworkUri = key
            miniPlayerArt.setImageResource(R.drawable.ic_orbit_planet)
            lifecycleScope.launch {
                val bitmap = withContext(Dispatchers.IO) {
                    MediaArtworkLoader.loadArtworkBitmap(this@MainActivity, uri, dp(48))
                }
                if (miniArtworkUri != key || isDestroyed) {
                    bitmap?.recycle()
                    return@launch
                }
                if (bitmap != null) {
                    miniPlayerArt.imageTintList = null
                    miniPlayerArt.setImageBitmap(bitmap)
                }
            }
        }
        updateFolderControls()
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

                        override fun onPositionDiscontinuity(
                            oldPosition: androidx.media3.common.Player.PositionInfo,
                            newPosition: androidx.media3.common.Player.PositionInfo,
                            reason: Int,
                        ) {
                            val trackTransition =
                                reason == androidx.media3.common.Player
                                    .DISCONTINUITY_REASON_AUTO_TRANSITION ||
                                    reason == androidx.media3.common.Player
                                        .DISCONTINUITY_REASON_SEEK ||
                                    reason == androidx.media3.common.Player
                                        .DISCONTINUITY_REASON_SKIP
                            if (!trackTransition ||
                                oldPosition.mediaItemIndex == newPosition.mediaItemIndex
                            ) return
                            saveProgressAtPosition(
                                mediaController,
                                oldPosition.mediaItemIndex,
                                oldPosition.positionMs,
                            )
                        }

                        override fun onMediaItemTransition(
                            mediaItem: PlayerMediaItem?,
                            reason: Int,
                        ) {
                            val uri = mediaItem?.localConfiguration?.uri ?: return
                            playerView.post {
                                val currentIndex = mediaController.currentMediaItemIndex
                                val currentItem = mediaController.currentMediaItem ?: return@post
                                if (currentItem.localConfiguration?.uri != uri) return@post
                                val title = currentItem.mediaMetadata.title?.toString()
                                    ?: getString(R.string.now_playing)
                                nowPlaying.text = title
                                titleText.text = title
                                updateSpeedButton()
                                saveLastPlayback()
                                saveCurrentMediaProgress()
                                updateAudioCover(currentItem)
                                loadMediaMetadataAsync(
                                    mediaController,
                                    currentIndex,
                                    currentItem,
                                    playbackRequestId,
                                )
                            }
                        }

                        override fun onTracksChanged(tracks: Tracks) {
                            updateAudioCover(mediaController.currentMediaItem)
                            saveLastPlayback()
                        }

                        override fun onMediaMetadataChanged(mediaMetadata: MediaMetadata) {
                            updateAudioPlayerMetadata(mediaController.currentMediaItem)
                        }

                        override fun onIsPlayingChanged(isPlaying: Boolean) {
                            updateAudioPlayerScreen()
                            updateMiniPlayer()
                        }

                        override fun onPlaybackStateChanged(playbackState: Int) {
                            updateAudioPlayerProgress()
                            updateMiniPlayer()
                        }

                        override fun onPlaybackParametersChanged(
                            playbackParameters: androidx.media3.common.PlaybackParameters,
                        ) {
                            updateSpeedButton()
                        }
                    })
                    mediaController.currentMediaItem?.let { currentItem ->
                        updateAudioCover(currentItem)
                        loadMediaMetadataAsync(
                            mediaController,
                            mediaController.currentMediaItemIndex,
                            currentItem,
                            playbackRequestId,
                        )
                    }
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
            allMediaList = result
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

    @Suppress("DEPRECATION")
    private fun queryMedia(collection: Uri, isVideo: Boolean): List<MediaItemModel> {
        val projection = mutableListOf(
            MediaStore.MediaColumns._ID,
            MediaStore.MediaColumns.DISPLAY_NAME,
            MediaStore.MediaColumns.TITLE,
            MediaStore.MediaColumns.MIME_TYPE,
            MediaStore.MediaColumns.DURATION,
        )
        val hasBucketColumns = Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q
        if (hasBucketColumns) {
            projection += MediaStore.MediaColumns.BUCKET_ID
            projection += MediaStore.MediaColumns.BUCKET_DISPLAY_NAME
        } else {
            projection += MediaStore.MediaColumns.DATA
        }
        val result = mutableListOf<MediaItemModel>()
        contentResolver.query(
            collection, projection.toTypedArray(),
            null,
            null,
            "${MediaStore.MediaColumns.TITLE} COLLATE NOCASE ASC",
        )?.use { cursor ->
            val idColumn = cursor.getColumnIndexOrThrow(MediaStore.MediaColumns._ID)
            val nameColumn = cursor.getColumnIndexOrThrow(MediaStore.MediaColumns.DISPLAY_NAME)
            val titleColumn = cursor.getColumnIndexOrThrow(MediaStore.MediaColumns.TITLE)
            val mimeColumn = cursor.getColumnIndexOrThrow(MediaStore.MediaColumns.MIME_TYPE)
            val durationColumn = cursor.getColumnIndexOrThrow(MediaStore.MediaColumns.DURATION)
            val bucketIdColumn = if (hasBucketColumns) {
                cursor.getColumnIndex(MediaStore.MediaColumns.BUCKET_ID)
            } else {
                -1
            }
            val bucketNameColumn = if (hasBucketColumns) {
                cursor.getColumnIndex(MediaStore.MediaColumns.BUCKET_DISPLAY_NAME)
            } else {
                -1
            }
            val legacyPathColumn = if (!hasBucketColumns) {
                cursor.getColumnIndex(MediaStore.MediaColumns.DATA)
            } else {
                -1
            }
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
                val legacyFolder = if (legacyPathColumn >= 0) {
                    cursor.getString(legacyPathColumn)?.let { java.io.File(it).parentFile }
                } else {
                    null
                }
                val bucketName = if (bucketNameColumn >= 0) {
                    cursor.getString(bucketNameColumn)?.takeIf(String::isNotBlank)
                } else {
                    legacyFolder?.name?.takeIf(String::isNotBlank)
                } ?: getString(R.string.internal_storage)
                val bucketId = if (bucketIdColumn >= 0) {
                    cursor.getString(bucketIdColumn)?.takeIf(String::isNotBlank)
                } else {
                    legacyFolder?.absolutePath?.takeIf(String::isNotBlank)
                } ?: bucketName
                result += MediaItemModel(
                    uri = ContentUris.withAppendedId(collection, id),
                    title = title,
                    fileType = fileType,
                    mimeType = mimeType,
                    durationMs = cursor.getLong(durationColumn),
                    isVideo = isVideo,
                    bucketId = bucketId,
                    bucketName = bucketName,
                )
            }
        }
        return result
    }

    private fun playMediaAt(position: Int) {
        if (controller == null) return
        if (position !in displayedItems.indices) return
        val queue = if (isInsideFolderView) currentFolderMediaList else displayedItems
        val selectedItem = displayedItems[position]
        val startIndex = queue.indexOfFirst { it.uri == selectedItem.uri }
            .takeIf { it >= 0 } ?: return
        playMediaQueue(queue, startIndex)
    }

    private fun openFolderAt(position: Int) {
        if (position !in filteredFolderList.indices) return
        currentFolder = filteredFolderList[position]
        currentFolderMediaList = allMediaList
            .filter { it.bucketId == currentFolder?.bucketId }
            .sortedBy { it.title.lowercase(Locale.ROOT) }
        isInsideFolderView = true
        currentFolderTitle.text = currentFolder?.bucketName
        updateMainHeader()
        mediaSearch.text?.clear()
        mediaTabs.getTabAt(TAB_FOLDER)?.select()
        updateFolderControls()
        renderSelectedMedia()
    }

    private fun playFolderAt(startIndex: Int) {
        if (controller == null) return
        if (currentFolderMediaList.isEmpty() || startIndex !in currentFolderMediaList.indices) return
        playMediaQueue(currentFolderMediaList, startIndex)
    }

    private fun playMediaQueue(queue: List<MediaItemModel>, startIndex: Int) {
        val mediaController = controller ?: return
        val selectedItem = queue.getOrNull(startIndex) ?: return
        saveCurrentMediaProgress()
        val requestId = ++playbackRequestId
        artworkMetadataRequestKey = null
        val resumePositionMs = resumePositionFor(selectedItem.uri, selectedItem.durationMs)
        val playerItems = queue.map(::toPlayerMediaItem)
        mediaController.setMediaItems(playerItems, startIndex, resumePositionMs)
        mediaController.prepare()
        mediaController.play()
        rememberLastPlaybackSlot(
            selectedItem.uri,
            selectedItem.title,
            resumePositionMs,
            selectedItem.durationMs,
            selectedItem.isVideo,
        )
        loadMediaMetadataAsync(
            mediaController,
            startIndex,
            playerItems[startIndex],
            requestId,
        )
        if (resumePositionMs > 5_000L) showResumedSnackbar(resumePositionMs)
    }

    private fun requestExitFolderView() {
        val folderName = currentFolder?.bucketName ?: getString(R.string.folder)
        MaterialAlertDialogBuilder(this)
            .setTitle(R.string.leave_playlist_title)
            .setMessage(getString(R.string.leave_playlist_message, folderName))
            .setNegativeButton(R.string.cancel, null)
            .setPositiveButton(R.string.leave) { _, _ -> exitFolderView() }
            .show()
    }

    private fun exitFolderView() {
        isInsideFolderView = false
        currentFolder = null
        currentFolderMediaList = emptyList()
        mediaSearch.text?.clear()
        updateMainHeader()
        updateFolderControls()
        renderSelectedMedia()
    }

    private fun updateFolderControls() {
        if (!::openFileFab.isInitialized) return
        val folderTabSelected = mediaTabs.selectedTabPosition == TAB_FOLDER
        if (!isFullscreen) {
            val showVideoPlayer = !folderTabSelected && isVideoPlaying()
            playerContainer.visibility = if (showVideoPlayer) View.VISIBLE else View.GONE
            playerDivider.visibility = if (showVideoPlayer) View.VISIBLE else View.GONE
        }
        audioInfo.visibility = if (!folderTabSelected && !isFullscreen &&
            audioCoverCard.visibility == View.VISIBLE
        ) {
            View.VISIBLE
        } else {
            View.GONE
        }
        val showFolderGridAction = folderTabSelected && !isInsideFolderView && !isFullscreen
        folderToolbar.visibility =
            if (!isFullscreen && isInsideFolderView) View.VISIBLE else View.GONE
        playAllFoldersButton.visibility =
            if (showFolderGridAction) View.VISIBLE else View.GONE
        openFileFab.visibility =
            if (!isFullscreen && !folderTabSelected) View.VISIBLE else View.GONE
        openFileFab.setImageResource(
            if (isInsideFolderView) R.drawable.ic_close else R.drawable.ic_add,
        )
        openFileFab.contentDescription = getString(
            if (isInsideFolderView) R.string.leave_playlist else R.string.open_file_description,
        )
        fullscreenBackCallback.isEnabled =
            isFullscreen || isInsideFolderView || isAudioPlayerOpen
        updateBottomOverlays()
    }

    private fun updateBottomOverlays() {
        if (!::miniPlayer.isInitialized || !::mediaList.isInitialized) return
        val miniOffset = if (miniPlayer.visibility == View.VISIBLE) dp(80) else 0
        mediaList.setPadding(
            mediaList.paddingLeft,
            mediaList.paddingTop,
            mediaList.paddingRight,
            dp(4) + bottomSystemInset + dp(96),
        )
        (miniPlayer.layoutParams as? FrameLayout.LayoutParams)?.let { params ->
            params.bottomMargin = dp(12) + bottomSystemInset
            miniPlayer.layoutParams = params
        }
        (openFileFab.layoutParams as? FrameLayout.LayoutParams)?.let { params ->
            params.bottomMargin = dp(16) + bottomSystemInset + miniOffset
            openFileFab.layoutParams = params
        }
        (playAllFoldersButton.layoutParams as? FrameLayout.LayoutParams)?.let { params ->
            params.bottomMargin = dp(14) + bottomSystemInset + miniOffset
            playAllFoldersButton.layoutParams = params
        }
    }

    private fun updateMainHeader() {
        if (!::mainTitle.isInitialized || !::mediaTabs.isInitialized) return
        val folderSelected = mediaTabs.selectedTabPosition == TAB_FOLDER
        mainTitle.text = when {
            isInsideFolderView -> currentFolder?.bucketName ?: getString(R.string.folder)
            folderSelected -> getString(R.string.folder)
            else -> getString(R.string.app_name)
        }
        mainSubtitle.text = when {
            isInsideFolderView -> getString(R.string.folder_contents_subtitle)
            folderSelected -> getString(R.string.internal_storage)
            else -> getString(R.string.library_subtitle)
        }
        mediaSectionTitle.visibility = if (folderSelected) View.GONE else View.VISIBLE
        if (folderSelected || isInsideFolderView) {
            resumeCard.visibility = View.GONE
        } else if (::resumeCard.isInitialized) {
            updateResumeCard()
        }
    }

    private fun playDocument(uri: Uri) {
        val mediaController = controller
        if (mediaController == null) {
            pendingDocument = uri
            return
        }
        saveCurrentMediaProgress()
        try {
            contentResolver.takePersistableUriPermission(
                uri,
                android.content.Intent.FLAG_GRANT_READ_URI_PERMISSION,
            )
        } catch (exception: SecurityException) {
            showToast(getString(R.string.file_open_error))
        }
        val requestId = ++playbackRequestId
        artworkMetadataRequestKey = null
        val sameUri = preferences.getString(PREF_LAST_URI, null) == uri.toString()
        val knownDurationMs = allMediaList.firstOrNull { it.uri == uri }?.durationMs
            ?: if (sameUri) preferences.getLong(PREF_LAST_DURATION_MS, 0L) else 0L
        val resumePositionMs = resumePositionFor(uri, knownDurationMs)
        val displayName = uri.lastPathSegment ?: getString(R.string.unknown_media)
        val mediaItem = PlayerMediaItem.Builder()
            .setUri(uri)
            .setMediaMetadata(MediaMetadata.Builder().setTitle(displayName).build())
            .build()
        mediaController.setMediaItem(mediaItem, resumePositionMs)
        mediaController.prepare()
        mediaController.play()
        rememberLastPlaybackSlot(
            uri,
            displayName,
            resumePositionMs,
            if (sameUri) preferences.getLong(PREF_LAST_DURATION_MS, 0L) else 0L,
            if (sameUri) preferences.getBoolean(PREF_LAST_IS_VIDEO, false) else false,
        )
        loadMediaMetadataAsync(mediaController, 0, mediaItem, requestId)
        if (resumePositionMs > 5_000L) showResumedSnackbar(resumePositionMs)
    }

    private fun resumeLastPlayback() {
        val uri = preferences.getString(PREF_LAST_URI, null)?.let(Uri::parse)
        if (uri == null) {
            resumeCard.visibility = View.GONE
            showToast(getString(R.string.resume_unavailable))
            return
        }
        playDocument(uri)
    }

    private fun resumePositionFor(uri: Uri, durationMs: Long = 0L): Long {
        if (!preferences.getBoolean(PREF_REMEMBER_LAST_PLAY, true)) return 0L
        val uriString = uri.toString()
        val isLastPlayback = preferences.getString(PREF_LAST_URI, null) == uriString
        val progressPositionMs = playbackProgressStore.getProgress(uriString)
        val lastPlaybackPositionMs = if (isLastPlayback) {
            preferences.getLong(PREF_LAST_POSITION_MS, 0L).coerceAtLeast(0L)
        } else {
            0L
        }
        val savedPositionMs = maxOf(progressPositionMs, lastPlaybackPositionMs)
        val knownDurationMs = durationMs.takeIf { it > 0L && it != C.TIME_UNSET }
            ?: if (isLastPlayback) preferences.getLong(PREF_LAST_DURATION_MS, 0L) else 0L
        if (savedPositionMs <= 0L || (
                knownDurationMs > 0L &&
                    savedPositionMs >= (knownDurationMs * 0.95).toLong()
            )
        ) {
            return 0L
        }
        return savedPositionMs
    }

    private fun rememberLastPlaybackSlot(
        uri: Uri,
        title: String,
        positionMs: Long,
        durationMs: Long,
        isVideo: Boolean,
    ) {
        if (!preferences.getBoolean(PREF_REMEMBER_LAST_PLAY, true)) return
        preferences.edit()
            .putString(PREF_LAST_URI, uri.toString())
            .putString(PREF_LAST_TITLE, title)
            .putLong(PREF_LAST_POSITION_MS, positionMs.coerceAtLeast(0L))
            .putLong(PREF_LAST_DURATION_MS, durationMs.coerceAtLeast(0L))
            .putBoolean(PREF_LAST_IS_VIDEO, isVideo)
            .apply()
        if (::resumeCard.isInitialized) updateResumeCard()
    }

    private fun saveLastPlayback() {
        if (!preferences.getBoolean(PREF_REMEMBER_LAST_PLAY, true)) return
        val currentController = controller ?: return
        val currentItem = currentController.currentMediaItem ?: return
        val uri = currentItem.localConfiguration?.uri ?: return
        val sameUri = preferences.getString(PREF_LAST_URI, null) == uri.toString()
        val title = currentItem.mediaMetadata.title?.toString()
            ?: (if (sameUri) preferences.getString(PREF_LAST_TITLE, null) else null)
            ?: getString(R.string.unknown_media)
        val duration = currentController.duration.takeIf {
            it > 0L && it != C.TIME_UNSET
        } ?: if (sameUri) preferences.getLong(PREF_LAST_DURATION_MS, 0L) else 0L
        val hasVideoTrack = currentController.currentTracks.groups
            .any { it.type == C.TRACK_TYPE_VIDEO }
        val isVideo = allMediaList.firstOrNull { it.uri == uri }?.isVideo
            ?: currentItem.localConfiguration?.mimeType?.startsWith("video/")
            ?: (hasVideoTrack || (sameUri && preferences.getBoolean(PREF_LAST_IS_VIDEO, false)))
        val position = currentController.currentPosition
        val playerDuration = currentController.duration
        if (position <= 0L || playerDuration <= 0L || playerDuration == C.TIME_UNSET) {
            return
        }
        val resumePosition = if (position >= (playerDuration * 0.95).toLong()) 0L else position
        preferences.edit()
            .putString(PREF_LAST_URI, uri.toString())
            .putString(PREF_LAST_TITLE, title)
            .putLong(PREF_LAST_POSITION_MS, resumePosition)
            .putLong(PREF_LAST_DURATION_MS, duration)
            .putBoolean(PREF_LAST_IS_VIDEO, isVideo)
            .apply()
        if (::resumeCard.isInitialized) updateResumeCard()
    }

    private fun saveCurrentMediaProgress() {
        val mediaController = controller ?: return
        saveProgressAtPosition(
            mediaController,
            mediaController.currentMediaItemIndex,
            mediaController.currentPosition,
        )
    }

    private fun saveProgressAtPosition(
        mediaController: MediaController,
        mediaItemIndex: Int,
        positionMs: Long,
    ) {
        if (mediaItemIndex !in 0 until mediaController.mediaItemCount) return
        val mediaItem = mediaController.getMediaItemAt(mediaItemIndex)
        val uri = mediaItem.localConfiguration?.uri ?: return
        if (positionMs <= 0L) return
        val storedDurationMs = allMediaList.firstOrNull { it.uri == uri }?.durationMs
        val playerDurationMs = if (mediaItemIndex == mediaController.currentMediaItemIndex) {
            mediaController.duration
        } else {
            0L
        }
        val durationMs = storedDurationMs?.takeIf { it > 0L }
            ?: playerDurationMs.takeIf { it > 0L && it != C.TIME_UNSET }
            ?: if (preferences.getString(PREF_LAST_URI, null) == uri.toString()) {
                preferences.getLong(PREF_LAST_DURATION_MS, 0L).takeIf { it > 0L }
            } else {
                null
            }
            ?: 0L
        if (durationMs <= 0L) return
        playbackProgressStore.saveProgress(uri.toString(), positionMs, durationMs)
        refreshMediaProgress()
    }

    private fun refreshMediaProgress() {
        if (!::mediaAdapter.isInitialized) return
        mediaAdapter.updateProgress(playbackProgressStore.getAllProgress())
    }

    private fun loadMediaMetadataAsync(
        mediaController: MediaController,
        mediaItemIndex: Int,
        mediaItem: PlayerMediaItem,
        requestId: Int,
    ) {
        val uri = mediaItem.localConfiguration?.uri ?: return
        if (mediaItemIndex < 0 || mediaItemIndex >= mediaController.mediaItemCount) return
        val currentItem = mediaController.getMediaItemAt(mediaItemIndex)
        if (currentItem.localConfiguration?.uri != uri) return
        val requestKey = "$requestId:$mediaItemIndex:$uri"
        if (artworkMetadataRequestKey == requestKey) return
        artworkMetadataRequestKey = requestKey

        val preferredMimeType = currentItem.localConfiguration?.mimeType
        val model = allMediaList.firstOrNull { it.uri == uri }
        lifecycleScope.launch {
            val metadata = try {
                withContext(Dispatchers.IO) {
                    val mimeType = model?.mimeType ?: preferredMimeType
                        ?: contentResolver.getType(uri)
                    val title = model?.title ?: queryDisplayName(uri)
                    val isVideo = model?.isVideo ?: mimeType?.startsWith("video/") == true
                    val artworkData = if (isVideo) {
                        null
                    } else {
                        MediaArtworkLoader.extractArtworkData(this@MainActivity, uri)
                    }
                    ResolvedMediaMetadata(title, mimeType, isVideo, artworkData)
                }
            } catch (exception: SecurityException) {
                Log.w(TAG, "Unable to read media metadata for $uri", exception)
                return@launch
            } catch (exception: IllegalArgumentException) {
                Log.w(TAG, "Invalid media URI while reading metadata: $uri", exception)
                return@launch
            }

            if (
                requestId != playbackRequestId ||
                controller !== mediaController ||
                artworkMetadataRequestKey != requestKey ||
                mediaItemIndex >= mediaController.mediaItemCount
            ) {
                return@launch
            }
            val currentItem = mediaController.getMediaItemAt(mediaItemIndex)
            if (currentItem.localConfiguration?.uri != uri) return@launch

            val metadataBuilder = currentItem.mediaMetadata.buildUpon()
                .setTitle(metadata.title)
            metadata.artworkData?.let {
                metadataBuilder.setArtworkData(it, MediaMetadata.PICTURE_TYPE_FRONT_COVER)
            }
            val itemBuilder = currentItem.buildUpon()
                .setMediaMetadata(metadataBuilder.build())
            metadata.mimeType?.let(itemBuilder::setMimeType)
            val updatedItem = itemBuilder.build()
            mediaController.replaceMediaItem(mediaItemIndex, updatedItem)

            if (mediaController.currentMediaItemIndex == mediaItemIndex) {
                nowPlaying.text = metadata.title
                titleText.text = metadata.title
                updateAudioPlayerMetadata(updatedItem, model, metadata.isVideo)
                val duration = mediaController.duration.takeIf {
                    it > 0L && it != C.TIME_UNSET
                } ?: preferences.getLong(PREF_LAST_DURATION_MS, 0L)
                rememberLastPlaybackSlot(
                    uri,
                    metadata.title,
                    mediaController.currentPosition,
                    duration,
                    metadata.isVideo,
                )
            }
        }
    }

    private fun updateResumeCard() {
        val enabled = preferences.getBoolean(PREF_REMEMBER_LAST_PLAY, true)
        val uri = preferences.getString(PREF_LAST_URI, null)
        val position = preferences.getLong(PREF_LAST_POSITION_MS, 0L).coerceAtLeast(0L)
        val duration = preferences.getLong(PREF_LAST_DURATION_MS, 0L).coerceAtLeast(0L)
        if (!enabled || uri.isNullOrBlank() || position <= 0L) {
            resumeArtworkUri = null
            resumeArt.setImageResource(R.drawable.ic_orbit_planet)
            resumeCard.visibility = View.GONE
            return
        }
        resumeMediaTitle.text = preferences.getString(
            PREF_LAST_TITLE,
            getString(R.string.unknown_media),
        )
        resumePosition.text = getString(R.string.resume_position, formatMinutesSeconds(position))
        resumeProgress.progress = if (duration > 0L) {
            ((position.toDouble() / duration.toDouble()) * resumeProgress.max)
                .toInt().coerceIn(0, resumeProgress.max)
        } else {
            0
        }
        if (resumeArtworkUri != uri) {
            resumeArtworkUri = uri
            resumeArt.setImageResource(R.drawable.ic_orbit_planet)
            lifecycleScope.launch {
                val bitmap = withContext(Dispatchers.IO) {
                    MediaArtworkLoader.loadArtworkBitmap(
                        this@MainActivity,
                        Uri.parse(uri),
                        dp(48),
                    )
                }
                if (resumeArtworkUri != uri || isDestroyed) {
                    bitmap?.recycle()
                    return@launch
                }
                if (bitmap == null) {
                    resumeArt.setImageResource(R.drawable.ic_orbit_planet)
                } else {
                    resumeArt.imageTintList = null
                    resumeArt.setImageBitmap(bitmap)
                }
            }
        }
        resumeCard.visibility = View.VISIBLE
    }

    private fun showResumedSnackbar(positionMs: Long) {
        Snackbar.make(
            rootContent,
            getString(R.string.resumed_from, formatMinutesSeconds(positionMs)),
            Snackbar.LENGTH_LONG,
        )
            .setAction(R.string.start_over) {
                controller?.seekTo(0L)
                controller?.currentMediaItem?.localConfiguration?.uri?.let { uri ->
                    playbackProgressStore.clearProgress(uri.toString())
                }
                preferences.edit().putLong(PREF_LAST_POSITION_MS, 0L).apply()
                resumeCard.visibility = View.GONE
            }
            .show()
    }

    private fun toPlayerMediaItem(item: MediaItemModel): PlayerMediaItem {
        return PlayerMediaItem.Builder()
            .setUri(item.uri)
            .setMimeType(item.mimeType)
            .setMediaMetadata(MediaMetadata.Builder().setTitle(item.title).build())
            .build()
    }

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

    private fun showMoreOptions() {
        val dialog = BottomSheetDialog(this)
        dialog.setContentView(R.layout.bottom_sheet_player_options)
        dialog.setOnShowListener {
            dialog.findViewById<View>(com.google.android.material.R.id.design_bottom_sheet)
                ?.setBackgroundResource(android.R.color.transparent)
        }
        dialog.findViewById<View>(R.id.player_option_channel)?.setOnClickListener {
            dialog.dismiss()
            showAudioChannelPicker()
        }
        dialog.findViewById<View>(R.id.player_option_peq)?.setOnClickListener {
            dialog.dismiss()
            showEqualizer()
        }
        dialog.findViewById<View>(R.id.player_option_resolution)?.setOnClickListener {
            dialog.dismiss()
            showVideoResolution()
        }
        dialog.findViewById<View>(R.id.player_option_sleep_timer)?.setOnClickListener {
            dialog.dismiss()
            showSleepTimerDialog()
        }
        dialog.show()
    }

    private fun showAudioChannelPicker() {
        val modeKeys = arrayOf(
            CHANNEL_MODE_STEREO,
            CHANNEL_MODE_MONO,
            CHANNEL_MODE_SWAP,
            CHANNEL_MODE_LEFT_ONLY,
            CHANNEL_MODE_RIGHT_ONLY,
        )
        val modes = resources.getStringArray(R.array.audio_channel_modes)
        val currentMode = preferences.getString(PREF_AUDIO_CHANNEL_MODE, CHANNEL_MODE_STEREO)
        val selectedIndex = modeKeys.indexOf(currentMode).coerceAtLeast(0)
        MaterialAlertDialogBuilder(this)
            .setTitle(R.string.audio_channel)
            .setSingleChoiceItems(modes, selectedIndex) { dialog, index ->
                preferences.edit().putString(PREF_AUDIO_CHANNEL_MODE, modeKeys[index]).apply()
                updateAudioPlayerMetadata(controller?.currentMediaItem)
                dialog.dismiss()
            }
            .setNegativeButton(R.string.close, null)
            .show()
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
        playerView.findViewById<TextView>(R.id.btn_speed)?.text =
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
        saveCurrentMediaProgress()
        controller?.stop()
        controller?.clearMediaItems()
        nowPlaying.text = getString(R.string.now_playing)
        titleText.text = ""
        updateAudioCover(null)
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
            val baseHeight = bar.layoutParams.height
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
                bar.layoutParams = bar.layoutParams.apply {
                    height = baseHeight + if (isTopBar) safeInsets.top else safeInsets.bottom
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
        val skipSeconds = preferences.getInt(PREF_SKIP_SECONDS, DEFAULT_SKIP_SECONDS)
            .coerceIn(1, 60)
        return skipSeconds.toLong() * seekTapCount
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
        indicator.scaleX = 0.84f
        indicator.scaleY = 0.84f
        indicator.visibility = View.VISIBLE
        indicator.animate()
            .alpha(1f)
            .scaleX(1f)
            .scaleY(1f)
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
        val deltaMs = gesturePreviewPosition - gestureStartPosition
        val deltaSign = if (deltaMs >= 0L) "+" else "-"
        seekPreview.text = getString(
            R.string.seek_preview_format,
            formatPlaybackTime(gesturePreviewPosition),
            deltaSign,
            formatMinutesSeconds(kotlin.math.abs(deltaMs)),
        )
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

    private fun formatMinutesSeconds(positionMs: Long): String {
        val totalSeconds = (positionMs / 1_000L).coerceAtLeast(0L)
        return String.format(Locale.ROOT, "%02d:%02d", totalSeconds / 60L, totalSeconds % 60L)
    }

    private fun showEqualizer() {
        startActivity(Intent(this, PeqActivity::class.java))
    }

    private fun toggleFullscreen(fullscreen: Boolean = !isFullscreen) {
        setFullscreen(fullscreen)
    }

    private fun setFullscreen(fullscreen: Boolean) {
        isFullscreen = fullscreen
        fullscreenBackCallback.isEnabled = fullscreen
        playerView.setFullscreenButtonState(fullscreen)
        applyResponsiveLayout()

        topBar.visibility = if (fullscreen) View.GONE else View.VISIBLE
        nowPlaying.visibility = View.GONE
        audioInfo.visibility =
            if (!fullscreen && audioCoverCard.visibility == View.VISIBLE) View.VISIBLE else View.GONE
        playerDivider.visibility = if (!fullscreen && playerContainer.visibility == View.VISIBLE) {
            View.VISIBLE
        } else {
            View.GONE
        }
        mediaTabs.visibility = if (fullscreen) View.GONE else View.VISIBLE
        mediaSearchContainer.visibility = if (fullscreen) View.GONE else View.VISIBLE
        folderToolbar.visibility = if (!fullscreen && isInsideFolderView) View.VISIBLE else View.GONE
        emptyState.visibility = if (fullscreen) View.GONE else {
            if (displayedItems.isEmpty()) View.VISIBLE else View.GONE
        }
        mediaList.visibility = if (fullscreen) View.GONE else View.VISIBLE
        resumeCard.visibility = if (fullscreen) View.GONE else {
            if (preferences.getBoolean(PREF_REMEMBER_LAST_PLAY, true) &&
                preferences.getLong(PREF_LAST_POSITION_MS, 0L) > 0L
            ) View.VISIBLE else View.GONE
        }
        openFileFab.visibility = if (fullscreen) View.GONE else View.VISIBLE
        updateFolderControls()

        rootContent.setPadding(
            if (fullscreen) 0 else resources.getDimensionPixelSize(
                R.dimen.main_horizontal_padding,
            ),
            if (fullscreen) 0 else resources.getDimensionPixelSize(R.dimen.main_top_padding),
            if (fullscreen) 0 else resources.getDimensionPixelSize(
                R.dimen.main_horizontal_padding,
            ),
            0,
        )
        playerContainer.layoutParams = LinearLayout.LayoutParams(
            ViewGroup.LayoutParams.MATCH_PARENT,
            if (fullscreen) {
                ViewGroup.LayoutParams.MATCH_PARENT
            } else {
                resources.getDimensionPixelSize(
                    if (audioCoverCard.visibility == View.VISIBLE) {
                        R.dimen.player_audio_height
                    } else {
                        R.dimen.player_height
                    },
                )
            },
        ).apply {
            topMargin = if (fullscreen) 0 else resources.getDimensionPixelSize(
                R.dimen.player_top_margin,
            )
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
        aspectRatioButton.setImageResource(R.drawable.ic_aspect_ratio)
        aspectRatioButton.contentDescription = getString(R.string.aspect_ratio, modeLabel)
    }

    private fun dp(value: Int): Int =
        (value * resources.displayMetrics.density).toInt()

    private fun showEmptyState(message: String) {
        scanError = message
        allMediaList = emptyList()
        renderSelectedMedia()
    }

    private fun renderSelectedMedia() {
        if (isInsideFolderView) {
            setMediaGridMode(showFolders = false)
            displayedItems = currentFolderMediaList.filter { item ->
                searchQuery.isBlank() || item.title.contains(searchQuery, ignoreCase = true)
            }
            mediaAdapter.submitList(displayedItems, "", null)
            emptyState.text = if (displayedItems.isEmpty()) {
                getString(if (searchQuery.isNotBlank()) R.string.media_not_found else R.string.no_folder_media)
            } else {
                ""
            }
            emptyState.visibility = if (displayedItems.isEmpty()) View.VISIBLE else View.GONE
            updateFolderControls()
            return
        }

        val selectedType = when (mediaTabs.selectedTabPosition) {
            1 -> false
            2 -> true
            else -> null
        }
        if (mediaTabs.selectedTabPosition == TAB_FOLDER) {
            setMediaGridMode(showFolders = true)
            filteredFolderList = allMediaList
                .groupBy(MediaItemModel::bucketId)
                .map { (bucketId, items) ->
                    MediaFolderModel(
                        bucketId = bucketId,
                        bucketName = items.first().bucketName,
                        mediaCount = items.size,
                    )
                }
                .sortedBy { it.bucketName.lowercase(Locale.ROOT) }
            mediaAdapter.submitFolders(filteredFolderList, searchQuery)
            displayedItems = emptyList()
            emptyState.text = if (mediaAdapter.filteredFolders.isEmpty()) {
                getString(if (searchQuery.isNotBlank()) R.string.media_not_found else R.string.no_folders)
            } else {
                ""
            }
            emptyState.visibility =
                if (mediaAdapter.filteredFolders.isEmpty()) View.VISIBLE else View.GONE
            updateFolderControls()
            return
        }
        setMediaGridMode(showFolders = false)
        mediaAdapter.submitList(allMediaList, searchQuery, selectedType)
        displayedItems = mediaAdapter.filteredMediaList
        emptyState.text = scanError ?: when {
            displayedItems.isEmpty() && searchQuery.isNotBlank() ->
                getString(R.string.media_not_found)
            selectedType == true -> getString(R.string.no_video)
            selectedType == false -> getString(R.string.no_audio)
            else -> getString(R.string.no_media)
        }
        emptyState.visibility = if (displayedItems.isEmpty()) View.VISIBLE else View.GONE
        updateFolderControls()
    }

    private fun setMediaGridMode(showFolders: Boolean) {
        val layoutManager = mediaList.layoutManager as? GridLayoutManager ?: return
        layoutManager.spanCount = if (showFolders) 2 else 1
    }

    private fun showToast(message: String) {
        Toast.makeText(this, message, Toast.LENGTH_SHORT).show()
    }
}
