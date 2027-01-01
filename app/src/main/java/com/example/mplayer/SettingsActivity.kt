package com.example.mplayer

import android.os.Bundle
import android.os.Build
import android.view.Gravity
import android.view.View
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.NumberPicker
import android.widget.TextView
import androidx.appcompat.app.AlertDialog
import androidx.appcompat.app.AppCompatActivity
import androidx.core.view.ViewCompat
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import com.google.android.material.switchmaterial.SwitchMaterial

class SettingsActivity : AppCompatActivity() {
    private lateinit var settingsRoot: FrameLayout
    private lateinit var settingsContent: LinearLayout
    private lateinit var peqSettingsSummary: TextView
    private val preferences by lazy {
        getSharedPreferences(PREFERENCES_NAME, MODE_PRIVATE)
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        WindowCompat.setDecorFitsSystemWindows(window, false)
        WindowCompat.getInsetsController(window, window.decorView).apply {
            isAppearanceLightStatusBars = false
            isAppearanceLightNavigationBars = false
        }
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            window.isNavigationBarContrastEnforced = false
        }
        setContentView(R.layout.activity_settings)
        settingsRoot = findViewById(R.id.settings_root)
        settingsRoot.background = GalaxyBackgroundDrawable()
        settingsContent = findViewById(R.id.settings_content)
        ViewCompat.setOnApplyWindowInsetsListener(settingsRoot) { view, windowInsets ->
            val safeInsets = windowInsets.getInsets(
                WindowInsetsCompat.Type.systemBars() or
                    WindowInsetsCompat.Type.displayCutout(),
            )
            view.setPadding(
                safeInsets.left,
                safeInsets.top,
                safeInsets.right,
                safeInsets.bottom,
            )
            windowInsets
        }
        ViewCompat.requestApplyInsets(settingsRoot)
        settingsRoot.post { applyResponsiveWidth() }

        findViewById<View>(R.id.settings_back).setOnClickListener { finish() }
        val durationValue = findViewById<TextView>(R.id.skip_duration_value)
        fun updateDurationLabel() {
            durationValue.text = getString(
                R.string.skip_seconds_value,
                preferences.getInt(PREF_SKIP_SECONDS, DEFAULT_SKIP_SECONDS),
            )
        }
        findViewById<View>(R.id.skip_duration_row).setOnClickListener {
            showSkipDurationDialog { updateDurationLabel() }
        }
        updateDurationLabel()

        findViewById<SwitchMaterial>(R.id.remember_last_play_switch).apply {
            isChecked = preferences.getBoolean(PREF_REMEMBER_LAST_PLAY, true)
            setOnCheckedChangeListener { _, checked ->
                preferences.edit().putBoolean(PREF_REMEMBER_LAST_PLAY, checked).apply()
            }
        }
        val channelModeValue = findViewById<TextView>(R.id.audio_channel_value)
        val channelModes = resources.getStringArray(R.array.audio_channel_modes)
        val channelModeKeys = arrayOf(
            CHANNEL_MODE_STEREO,
            CHANNEL_MODE_MONO,
            CHANNEL_MODE_SWAP,
            CHANNEL_MODE_LEFT_ONLY,
            CHANNEL_MODE_RIGHT_ONLY,
        )
        fun updateChannelModeLabel() {
            val savedMode = preferences.getString(PREF_AUDIO_CHANNEL_MODE, CHANNEL_MODE_STEREO)
            val index = channelModeKeys.indexOf(savedMode).coerceAtLeast(0)
            channelModeValue.text = getString(R.string.audio_channel_mode_summary, channelModes[index])
        }
        updateChannelModeLabel()
        findViewById<View>(R.id.audio_channel_row).setOnClickListener {
            val currentMode = preferences.getString(PREF_AUDIO_CHANNEL_MODE, CHANNEL_MODE_STEREO)
            val selectedIndex = channelModeKeys.indexOf(currentMode).coerceAtLeast(0)
            AlertDialog.Builder(this)
                .setTitle(R.string.audio_channel)
                .setSingleChoiceItems(channelModes, selectedIndex) { dialog, index ->
                    val mode = channelModeKeys[index]
                    preferences.edit().putString(PREF_AUDIO_CHANNEL_MODE, mode).apply()
                    updateChannelModeLabel()
                    dialog.dismiss()
                }
                .setNegativeButton(R.string.close, null)
                .show()
        }
        findViewById<View>(R.id.peq_row).setOnClickListener {
            startActivity(android.content.Intent(this, PeqActivity::class.java))
        }
        peqSettingsSummary = findViewById(R.id.peq_settings_summary)
        updatePeqSettingsSummary()
    }

    override fun onResume() {
        super.onResume()
        if (::peqSettingsSummary.isInitialized) updatePeqSettingsSummary()
    }

    private fun updatePeqSettingsSummary() {
        val peqEnabled = preferences.getBoolean(PeqActivity.PREF_PEQ_ENABLED, false)
        val preset = preferences.getInt(
            PeqActivity.PREF_PEQ_PRESET,
            PeqActivity.PRESET_CUSTOM,
        ).coerceIn(PeqActivity.PRESET_FLAT, PeqActivity.PRESET_CUSTOM)
        val presetName = resources.getStringArray(R.array.peq_presets)[preset]
        peqSettingsSummary.text = getString(
            R.string.settings_peq_summary,
            getString(
                if (peqEnabled) R.string.peq_status_enabled else R.string.peq_status_disabled,
            ),
            presetName,
        )
    }

    private fun applyResponsiveWidth() {
        val availableWidth = settingsRoot.width - settingsRoot.paddingLeft - settingsRoot.paddingRight
        if (availableWidth <= 0) return
        val maxWidth = resources.getDimensionPixelSize(R.dimen.settings_content_max_width)
        val params = settingsContent.layoutParams as FrameLayout.LayoutParams
        params.width = minOf(availableWidth, maxWidth)
        params.gravity = Gravity.TOP or Gravity.CENTER_HORIZONTAL
        settingsContent.layoutParams = params
    }

    private fun showSkipDurationDialog(updateLabel: () -> Unit) {
        val choices = arrayOf("5s", "10s", "15s", "30s", getString(R.string.custom))
        val currentSeconds = preferences.getInt(PREF_SKIP_SECONDS, DEFAULT_SKIP_SECONDS)
        val selected = listOf(5, 10, 15, 30).indexOf(currentSeconds).let {
            if (it >= 0) it else choices.lastIndex
        }
        AlertDialog.Builder(this)
            .setTitle(R.string.double_tap_skip_duration)
            .setSingleChoiceItems(choices, selected) { dialog, index ->
                if (index < 4) {
                    preferences.edit().putInt(PREF_SKIP_SECONDS, listOf(5, 10, 15, 30)[index])
                        .apply()
                    updateLabel()
                    dialog.dismiss()
                } else {
                    dialog.dismiss()
                    showCustomDurationDialog(updateLabel, currentSeconds)
                }
            }
            .setNegativeButton(R.string.close, null)
            .show()
    }

    private fun showCustomDurationDialog(updateLabel: () -> Unit, currentSeconds: Int) {
        val picker = NumberPicker(this).apply {
            minValue = 1
            maxValue = 60
            value = currentSeconds.coerceIn(minValue, maxValue)
            wrapSelectorWheel = false
        }
        AlertDialog.Builder(this)
            .setTitle(R.string.custom_skip_title)
            .setView(picker)
            .setPositiveButton(R.string.start) { _, _ ->
                preferences.edit().putInt(PREF_SKIP_SECONDS, picker.value).apply()
                updateLabel()
            }
            .setNegativeButton(R.string.close, null)
            .show()
    }
}

internal const val PREFERENCES_NAME = "astreo_preferences"
internal const val PREF_SKIP_SECONDS = "pref_skip_seconds"
internal const val PREF_REMEMBER_LAST_PLAY = "pref_remember_last_play"
internal const val PREF_AUDIO_CHANNEL_MODE = "pref_audio_channel_mode"
internal const val PREF_LAST_URI = "last_uri"
internal const val PREF_LAST_TITLE = "last_title"
internal const val PREF_LAST_POSITION_MS = "last_position_ms"
internal const val PREF_LAST_DURATION_MS = "last_duration_ms"
internal const val PREF_LAST_IS_VIDEO = "last_is_video"
internal const val DEFAULT_SKIP_SECONDS = 10
internal const val CHANNEL_MODE_STEREO = "stereo"
internal const val CHANNEL_MODE_MONO = "mono"
internal const val CHANNEL_MODE_SWAP = "swap"
internal const val CHANNEL_MODE_LEFT_ONLY = "left_only"
internal const val CHANNEL_MODE_RIGHT_ONLY = "right_only"
