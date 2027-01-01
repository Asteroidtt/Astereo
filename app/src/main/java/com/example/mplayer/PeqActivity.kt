package com.example.mplayer

import android.content.res.ColorStateList
import android.os.Build
import android.os.Bundle
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.widget.ArrayAdapter
import android.widget.HorizontalScrollView
import android.widget.LinearLayout
import android.widget.SeekBar
import android.widget.Spinner
import android.widget.TextView
import android.widget.Toast
import androidx.appcompat.app.AppCompatActivity
import androidx.core.view.ViewCompat
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import com.google.android.material.button.MaterialButton
import com.google.android.material.card.MaterialCardView
import com.google.android.material.switchmaterial.SwitchMaterial
import java.util.Locale
import kotlin.math.exp
import kotlin.math.ln
import kotlin.math.pow
import kotlin.math.roundToInt

class PeqActivity : AppCompatActivity() {
    private val preferences by lazy {
        getSharedPreferences(PREFERENCES_NAME, MODE_PRIVATE)
    }
    private val bands = mutableListOf<PeqBandModel>()
    private lateinit var presetSpinner: Spinner
    private lateinit var filterSpinner: Spinner
    private lateinit var curveView: PeqCurveView
    private lateinit var globalGainSlider: SeekBar
    private lateinit var globalGainValue: TextView
    private lateinit var bandCard: MaterialCardView
    private lateinit var activeBandTitle: TextView
    private lateinit var activeBandSummary: TextView
    private lateinit var filterDescription: TextView
    private lateinit var bandSelector: LinearLayout
    private lateinit var filterContainer: LinearLayout
    private lateinit var gainSlider: SeekBar
    private lateinit var frequencySlider: SeekBar
    private lateinit var qSlider: SeekBar
    private lateinit var gainValue: TextView
    private lateinit var frequencyValue: TextView
    private lateinit var qValue: TextView
    private var selectedPreset = PRESET_CUSTOM
    private var activeBandIndex = 0
    private var globalGainDb = 0f
    private var updatingPreset = false
    private var bindingControls = false
    private val bandButtons = mutableListOf<MaterialButton>()
    private val filterButtons = mutableListOf<MaterialButton>()
    private val presetButtons = mutableListOf<Pair<Int, MaterialButton>>()
    private var updatingFilter = false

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
        setContentView(R.layout.dialog_peq)
        findViewById<View>(R.id.peq_scroll_root).background = GalaxyBackgroundDrawable()

        val root = findViewById<View>(R.id.peq_root)
        val basePaddingLeft = root.paddingLeft
        val basePaddingTop = root.paddingTop
        val basePaddingRight = root.paddingRight
        val basePaddingBottom = root.paddingBottom
        ViewCompat.setOnApplyWindowInsetsListener(root) { view, windowInsets ->
            val safeInsets = windowInsets.getInsets(
                WindowInsetsCompat.Type.systemBars() or
                    WindowInsetsCompat.Type.displayCutout(),
            )
            view.setPadding(
                safeInsets.left + basePaddingLeft,
                safeInsets.top + basePaddingTop,
                safeInsets.right + basePaddingRight,
                safeInsets.bottom + basePaddingBottom,
            )
            windowInsets
        }
        ViewCompat.requestApplyInsets(root)

        findViewById<View>(R.id.peq_back).setOnClickListener { finish() }
        loadSavedValues()
        presetSpinner = findViewById(R.id.peq_preset)
        setupPresetSpinner()
        setupPresetButtons()

        curveView = findViewById(R.id.peq_curve)
        curveView.setBands(bands, activeBandIndex)
        curveView.setGlobalGain(globalGainDb)
        curveView.onBandChanged = { index, band ->
            if (index in bands.indices) {
                bands[index] = band
                persistBand(band)
                bindActiveBand()
                markCustomPreset()
            }
        }
        curveView.onActiveBandChanged = ::setActiveBand

        setupFilterSpinner()
        setupGlobalGain()
        setupBandControls()

        val controlsContainer = findViewById<ViewGroup>(R.id.peq_controls_container)
        val enabled = findViewById<SwitchMaterial>(R.id.peq_enabled)
        enabled.isChecked = preferences.getBoolean(PREF_PEQ_ENABLED, false)
        enabled.setOnCheckedChangeListener { _, checked ->
            preferences.edit().putBoolean(PREF_PEQ_ENABLED, checked).apply()
            updateControlsEnabled(controlsContainer, checked)
        }

        findViewById<MaterialButton>(R.id.peq_reset).setOnClickListener {
            applyPreset(PRESET_FLAT)
        }
        findViewById<MaterialButton>(R.id.peq_save_preset).setOnClickListener {
            saveAllValues()
            setPreset(PRESET_CUSTOM)
            Toast.makeText(this, R.string.preset_saved, Toast.LENGTH_SHORT).show()
        }
        updateControlsEnabled(
            controlsContainer,
            preferences.getBoolean(PREF_PEQ_ENABLED, false),
        )
    }

    private fun loadSavedValues() {
        globalGainDb = preferences.getFloat(PREF_PEQ_PREAMP, 0f).coerceIn(MIN_DB, MAX_DB)
        bands.clear()
        bands += PeqBandModel.DEFAULT_BANDS.map { defaults ->
            val legacyIndex = defaults.index - 1
            val filter = preferences.getString(
                peqBandFilterKey(defaults.index),
                PeqFilterType.P.name,
            )?.let { saved -> PeqFilterType.entries.firstOrNull { it.name == saved } }
                ?: PeqFilterType.P
            defaults.copy(
                filterType = filter,
                gainDb = preferences.getFloat(peqBandGainKey(legacyIndex), 0f)
                    .coerceIn(MIN_DB, MAX_DB),
                freqHz = preferences.getFloat(
                    peqBandFrequencyKey(defaults.index),
                    defaults.freqHz,
                ).coerceIn(MIN_FREQUENCY, MAX_FREQUENCY),
                qFactor = preferences.getFloat(peqBandQKey(legacyIndex), 1f)
                    .coerceIn(MIN_Q, MAX_Q),
            )
        }
        selectedPreset = preferences.getInt(PREF_PEQ_PRESET, PRESET_CUSTOM)
            .coerceIn(PRESET_FLAT, PRESET_CUSTOM)
    }

    private fun setupPresetSpinner() {
        presetSpinner.adapter = ArrayAdapter(
            this,
            android.R.layout.simple_spinner_item,
            resources.getStringArray(R.array.peq_presets),
        ).apply {
            setDropDownViewResource(android.R.layout.simple_spinner_dropdown_item)
        }
        updatingPreset = true
        presetSpinner.setSelection(selectedPreset, false)
        updatingPreset = false
        presetSpinner.onItemSelectedListener =
            object : android.widget.AdapterView.OnItemSelectedListener {
                override fun onNothingSelected(parent: android.widget.AdapterView<*>?) = Unit

                override fun onItemSelected(
                    parent: android.widget.AdapterView<*>?,
                    view: View?,
                    position: Int,
                    id: Long,
                ) {
                    if (!updatingPreset && position != selectedPreset) applyPreset(position)
                }
            }
    }

    private fun setupPresetButtons() {
        listOf(
                PRESET_FLAT to R.id.peq_preset_flat,
                PRESET_BASS to R.id.peq_preset_bass,
                PRESET_VOCAL to R.id.peq_preset_vocal,
                PRESET_TREBLE to R.id.peq_preset_treble,
        ).forEach { (preset, viewId) ->
            val button = findViewById<MaterialButton>(viewId)
            button.setOnClickListener { applyPreset(preset) }
            presetButtons += preset to button
        }
        updatePresetButtons()
    }

    private fun setupFilterSpinner() {
        filterSpinner = findViewById(R.id.peq_filter_spinner)
        filterSpinner.adapter = ArrayAdapter(
            this,
            android.R.layout.simple_spinner_item,
            PeqFilterType.entries.map { getString(it.labelResId) },
        ).apply {
            setDropDownViewResource(android.R.layout.simple_spinner_dropdown_item)
        }
        filterSpinner.onItemSelectedListener =
            object : android.widget.AdapterView.OnItemSelectedListener {
                override fun onNothingSelected(parent: android.widget.AdapterView<*>?) = Unit

                override fun onItemSelected(
                    parent: android.widget.AdapterView<*>?,
                    view: View?,
                    position: Int,
                    id: Long,
                ) {
                    if (!updatingFilter && position in PeqFilterType.entries.indices &&
                        activeBandIndex in bands.indices
                    ) {
                        updateBand(
                            activeBandIndex,
                            bands[activeBandIndex].copy(
                                filterType = PeqFilterType.entries[position],
                            ),
                        )
                    }
                }
            }
    }

    private fun setupGlobalGain() {
        globalGainSlider = findViewById(R.id.peq_preamp)
        globalGainValue = findViewById(R.id.peq_preamp_value)
        globalGainSlider.max = GLOBAL_GAIN_STEPS
        globalGainSlider.progress = gainToProgress(globalGainDb)
        globalGainValue.text = "${formatDb(globalGainDb)} dB"
        globalGainSlider.setOnSeekBarChangeListener(object : SeekBar.OnSeekBarChangeListener {
            override fun onProgressChanged(seekBar: SeekBar?, progress: Int, fromUser: Boolean) {
                if (!fromUser) return
                globalGainDb = (progress / 10f - 12f).coerceIn(MIN_DB, MAX_DB)
                globalGainValue.text = "${formatDb(globalGainDb)} dB"
                persistGlobalGain()
            }

            override fun onStartTrackingTouch(seekBar: SeekBar?) = Unit
            override fun onStopTrackingTouch(seekBar: SeekBar?) = Unit
        })
    }

    private fun setupBandControls() {
        bandCard = findViewById(R.id.peq_band_card)
        activeBandTitle = findViewById(R.id.peq_active_band_title)
        activeBandSummary = findViewById(R.id.peq_active_band_summary)
        filterDescription = findViewById(R.id.peq_filter_description)
        bandSelector = findViewById(R.id.peq_band_container)
        filterContainer = findViewById(R.id.peq_filter_container)
        gainSlider = findViewById(R.id.peq_band_gain_slider)
        frequencySlider = findViewById(R.id.peq_frequency_slider)
        qSlider = findViewById(R.id.peq_q_slider)
        gainValue = findViewById(R.id.peq_gain_value)
        frequencyValue = findViewById(R.id.peq_frequency_value)
        qValue = findViewById(R.id.peq_q_value)

        buildBandButtons()
        buildFilterButtons()
        setupBandSliders()
        setupAdjustmentButtons()
        setActiveBand(activeBandIndex)
    }

    private fun buildBandButtons() {
        bandSelector.removeAllViews()
        bandButtons.clear()
        bands.forEachIndexed { index, band ->
            val button = MaterialButton(this).apply {
                text = band.index.toString()
                textSize = 14f
                isAllCaps = false
                minWidth = dp(44)
                minHeight = dp(44)
                insetTop = 0
                insetBottom = 0
                cornerRadius = dp(14)
                setPadding(0, 0, 0, 0)
                contentDescription = getString(R.string.peq_band_number, band.index)
                setOnClickListener { setActiveBand(index) }
            }
            val params = LinearLayout.LayoutParams(dp(48), dp(48)).apply {
                marginEnd = dp(6)
            }
            bandSelector.addView(button, params)
            bandButtons += button
        }
    }

    private fun buildFilterButtons() {
        filterContainer.removeAllViews()
        filterButtons.clear()
        PeqFilterType.entries.forEach { filter ->
            val button = MaterialButton(this).apply {
                text = getString(filter.labelResId)
                textSize = 13f
                isAllCaps = false
                minWidth = dp(44)
                minHeight = dp(40)
                insetTop = 0
                insetBottom = 0
                cornerRadius = dp(12)
                setPadding(dp(8), 0, dp(8), 0)
                setOnClickListener {
                    updateBand(activeBandIndex, bands[activeBandIndex].copy(filterType = filter))
                }
            }
            val params = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.WRAP_CONTENT,
                dp(40),
            ).apply {
                marginEnd = dp(6)
            }
            filterContainer.addView(button, params)
            filterButtons += button
        }
    }

    private fun setupBandSliders() {
        gainSlider.max = BAND_GAIN_STEPS
        gainSlider.setOnSeekBarChangeListener(object : SeekBar.OnSeekBarChangeListener {
            override fun onProgressChanged(seekBar: SeekBar?, progress: Int, fromUser: Boolean) {
                if (fromUser && !bindingControls) {
                    updateBand(
                        activeBandIndex,
                        bands[activeBandIndex].copy(gainDb = progress / 10f - 12f),
                    )
                }
            }

            override fun onStartTrackingTouch(seekBar: SeekBar?) = Unit
            override fun onStopTrackingTouch(seekBar: SeekBar?) = Unit
        })

        frequencySlider.max = FREQUENCY_SLIDER_STEPS
        frequencySlider.setOnSeekBarChangeListener(object : SeekBar.OnSeekBarChangeListener {
            override fun onProgressChanged(seekBar: SeekBar?, progress: Int, fromUser: Boolean) {
                if (fromUser && !bindingControls) {
                    val ratio = progress.toFloat() / FREQUENCY_SLIDER_STEPS
                    val frequency = exp(
                        ln(MIN_FREQUENCY.toDouble()) +
                            ratio * ln(MAX_FREQUENCY / MIN_FREQUENCY).toDouble(),
                    ).toFloat()
                    updateBand(activeBandIndex, bands[activeBandIndex].copy(freqHz = frequency))
                }
            }

            override fun onStartTrackingTouch(seekBar: SeekBar?) = Unit
            override fun onStopTrackingTouch(seekBar: SeekBar?) = Unit
        })

        qSlider.max = Q_SLIDER_STEPS
        qSlider.setOnSeekBarChangeListener(object : SeekBar.OnSeekBarChangeListener {
            override fun onProgressChanged(seekBar: SeekBar?, progress: Int, fromUser: Boolean) {
                if (fromUser && !bindingControls) {
                    updateBand(
                        activeBandIndex,
                        bands[activeBandIndex].copy(qFactor = MIN_Q + progress / 100f),
                    )
                }
            }

            override fun onStartTrackingTouch(seekBar: SeekBar?) = Unit
            override fun onStopTrackingTouch(seekBar: SeekBar?) = Unit
        })
    }

    private fun setupAdjustmentButtons() {
        findViewById<View>(R.id.peq_gain_down).setOnClickListener {
            adjustBand { copy(gainDb = gainDb - 0.1f) }
        }
        findViewById<View>(R.id.peq_gain_up).setOnClickListener {
            adjustBand { copy(gainDb = gainDb + 0.1f) }
        }
        findViewById<View>(R.id.peq_frequency_down).setOnClickListener {
            adjustBand { copy(freqHz = freqHz / FREQUENCY_STEP) }
        }
        findViewById<View>(R.id.peq_frequency_up).setOnClickListener {
            adjustBand { copy(freqHz = freqHz * FREQUENCY_STEP) }
        }
        findViewById<View>(R.id.peq_q_down).setOnClickListener {
            adjustBand { copy(qFactor = qFactor - 0.1f) }
        }
        findViewById<View>(R.id.peq_q_up).setOnClickListener {
            adjustBand { copy(qFactor = qFactor + 0.1f) }
        }
    }

    private inline fun adjustBand(update: PeqBandModel.() -> PeqBandModel) {
        updateBand(activeBandIndex, bands[activeBandIndex].update())
    }

    private fun updateBand(index: Int, updated: PeqBandModel) {
        if (index !in bands.indices) return
        bands[index] = updated.copy(
            gainDb = updated.gainDb.coerceIn(MIN_DB, MAX_DB),
            freqHz = updated.freqHz.coerceIn(MIN_FREQUENCY, MAX_FREQUENCY),
            qFactor = updated.qFactor.coerceIn(MIN_Q, MAX_Q),
        )
        persistBand(bands[index])
        curveView.setBands(bands, activeBandIndex)
        bindActiveBand()
        markCustomPreset()
    }

    private fun bindActiveBand() {
        if (bands.isEmpty()) return
        val band = bands[activeBandIndex]
        bindingControls = true
        gainSlider.progress = gainToProgress(band.gainDb)
        frequencySlider.progress = frequencyToProgress(band.freqHz)
        qSlider.progress = ((band.qFactor - MIN_Q) * 100f).roundToInt()
            .coerceIn(0, Q_SLIDER_STEPS)
        bindingControls = false

        activeBandTitle.text = getString(R.string.peq_band_number, band.index)
        activeBandSummary.text = getString(
            R.string.peq_active_filter_summary,
            getString(band.filterType.labelResId),
            formatFrequencyLabel(band.freqHz),
        )
        filterDescription.setText(band.filterType.descriptionResId)
        gainValue.text = "${formatDb(band.gainDb)} dB"
        frequencyValue.text = formatFrequencyLabel(band.freqHz)
        qValue.text = formatDecimal(band.qFactor, 2)

        updatingFilter = true
        filterSpinner.setSelection(PeqFilterType.entries.indexOf(band.filterType), false)
        updatingFilter = false
        filterButtons.forEachIndexed { index, button ->
            val selected = PeqFilterType.entries[index] == band.filterType
            button.backgroundTintList = ColorStateList.valueOf(
                getColor(if (selected) R.color.accent else R.color.surface),
            )
            button.strokeColor = ColorStateList.valueOf(
                getColor(if (selected) R.color.accent_cyan else R.color.surface_outline),
            )
            button.setTextColor(getColor(if (selected) R.color.white else R.color.text_secondary))
        }
    }

    private fun setActiveBand(index: Int) {
        if (index !in bands.indices) return
        activeBandIndex = index
        curveView.setActiveBand(index)
        bandButtons.forEachIndexed { buttonIndex, button ->
            val active = buttonIndex == index
            button.backgroundTintList = ColorStateList.valueOf(
                getColor(if (active) R.color.accent else R.color.surface),
            )
            button.strokeColor = ColorStateList.valueOf(
                getColor(if (active) R.color.accent_cyan else R.color.surface_outline),
            )
            button.setTextColor(getColor(if (active) R.color.white else R.color.text_secondary))
        }
        bandCard.strokeColor = getColor(R.color.surface_outline)
        bindActiveBand()
    }

    private fun setGlobalGain(gain: Float) {
        globalGainDb = gain.coerceIn(MIN_DB, MAX_DB)
        globalGainSlider.progress = gainToProgress(globalGainDb)
        globalGainValue.text = "${formatDb(globalGainDb)} dB"
        persistGlobalGain()
    }

    private fun persistGlobalGain() {
        preferences.edit().putFloat(PREF_PEQ_PREAMP, globalGainDb).apply()
        curveView.setGlobalGain(globalGainDb)
        markCustomPreset()
    }

    private fun persistBand(band: PeqBandModel) {
        val legacyIndex = band.index - 1
        preferences.edit()
            .putFloat(peqBandGainKey(legacyIndex), band.gainDb)
            .putFloat(peqBandFrequencyKey(band.index), band.freqHz)
            .putFloat(peqBandQKey(legacyIndex), band.qFactor)
            .putString(peqBandFilterKey(band.index), band.filterType.name)
            .apply()
    }

    private fun saveAllValues() {
        val editor = preferences.edit()
            .putFloat(PREF_PEQ_PREAMP, globalGainDb)
            .putInt(PREF_PEQ_PRESET, selectedPreset)
        bands.forEach { band ->
            val legacyIndex = band.index - 1
            editor.putFloat(peqBandGainKey(legacyIndex), band.gainDb)
                .putFloat(peqBandFrequencyKey(band.index), band.freqHz)
                .putFloat(peqBandQKey(legacyIndex), band.qFactor)
                .putString(peqBandFilterKey(band.index), band.filterType.name)
        }
        editor.apply()
    }

    private fun applyPreset(preset: Int) {
        if (preset == PRESET_CUSTOM) {
            setPreset(PRESET_CUSTOM)
            return
        }
        val gains = when (preset) {
            PRESET_BASS -> floatArrayOf(6f, 5f, 4f, 2f, 0f, 0f, 0f, 0f, 0f, 0f)
            PRESET_VOCAL -> floatArrayOf(-2f, -1f, 0f, 2f, 4f, 4f, 2f, 0f, -1f, -2f)
            PRESET_TREBLE -> floatArrayOf(0f, 0f, 0f, 0f, 0f, 1f, 3f, 5f, 6f, 6f)
            else -> FloatArray(PeqBandModel.DEFAULT_BANDS.size)
        }
        globalGainDb = 0f
        bands.clear()
        bands += PeqBandModel.DEFAULT_BANDS.mapIndexed { index, defaults ->
            defaults.copy(gainDb = gains[index])
        }
        selectedPreset = preset
        saveAllValues()
        setGlobalGain(0f)
        curveView.setBands(bands, activeBandIndex)
        setActiveBand(activeBandIndex.coerceIn(0, bands.lastIndex))
        setPreset(preset)
    }

    private fun markCustomPreset() {
        if (selectedPreset != PRESET_CUSTOM) setPreset(PRESET_CUSTOM)
    }

    private fun setPreset(preset: Int) {
        selectedPreset = preset
        preferences.edit().putInt(PREF_PEQ_PRESET, preset).apply()
        updatingPreset = true
        presetSpinner.setSelection(preset, false)
        updatingPreset = false
        updatePresetButtons()
    }

    private fun updatePresetButtons() {
        presetButtons.forEach { (preset, button) ->
            val selected = selectedPreset == preset
            button.backgroundTintList = ColorStateList.valueOf(
                getColor(if (selected) R.color.accent else R.color.surface),
            )
            button.strokeColor = ColorStateList.valueOf(
                getColor(if (selected) R.color.accent_cyan else R.color.surface_outline),
            )
            button.setTextColor(
                getColor(if (selected) R.color.black else R.color.text_secondary),
            )
        }
    }

    private fun updateControlsEnabled(view: ViewGroup, enabled: Boolean) {
        view.alpha = if (enabled) 1f else 0.42f
        view.setEnabledRecursively(enabled)
    }

    private fun View.setEnabledRecursively(enabled: Boolean) {
        isEnabled = enabled
        if (this is ViewGroup) {
            for (index in 0 until childCount) {
                getChildAt(index).setEnabledRecursively(enabled)
            }
        }
    }

    private fun gainToProgress(gain: Float): Int =
        ((gain + 12f) * 10f).roundToInt().coerceIn(0, BAND_GAIN_STEPS)

    private fun frequencyToProgress(frequency: Float): Int {
        val ratio = ln(frequency.coerceIn(MIN_FREQUENCY, MAX_FREQUENCY).toDouble() /
            MIN_FREQUENCY.toDouble()) / ln(MAX_FREQUENCY / MIN_FREQUENCY).toDouble()
        return (ratio * FREQUENCY_SLIDER_STEPS).roundToInt()
            .coerceIn(0, FREQUENCY_SLIDER_STEPS)
    }

    private fun formatDb(value: Float): String = String.format(Locale.ROOT, "%+.1f", value)

    private fun formatDecimal(value: Float, decimals: Int): String =
        String.format(Locale.ROOT, "%.${decimals}f", value)

    private fun formatFrequencyLabel(frequencyHz: Float): String =
        String.format(Locale.ROOT, "%.0f Hz", frequencyHz)

    private fun dp(value: Int): Int =
        (value * resources.displayMetrics.density).roundToInt()

    companion object {
        const val PREF_PEQ_ENABLED = "peq_enabled"
        const val PREF_PEQ_PRESET = "peq_preset"
        const val PREF_PEQ_PREAMP = "peq_preamp_db"
        const val PRESET_FLAT = 0
        const val PRESET_BASS = 1
        const val PRESET_VOCAL = 2
        const val PRESET_TREBLE = 3
        const val PRESET_CUSTOM = 4
        const val MIN_DB = -12f
        const val MAX_DB = 12f
        const val MIN_FREQUENCY = 20f
        const val MAX_FREQUENCY = 20_000f
        const val MIN_Q = 0.1f
        const val MAX_Q = 10f
        const val GLOBAL_GAIN_STEPS = 240
        const val BAND_GAIN_STEPS = 240
        const val FREQUENCY_SLIDER_STEPS = 1_000
        const val Q_SLIDER_STEPS = 990
        val FREQUENCY_STEP = 2.0.pow(1.0 / 12.0).toFloat()

        fun peqBandGainKey(index: Int) = "peq_band_${index}_gain"
        fun peqBandQKey(index: Int) = "peq_band_${index}_q"
        fun peqBandFrequencyKey(index: Int) = "peq_band_${index}_freq_hz"
        fun peqBandFilterKey(index: Int) = "peq_band_${index}_filter_type"
    }
}
