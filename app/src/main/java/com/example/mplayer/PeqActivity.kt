package com.example.mplayer

import android.content.res.ColorStateList
import android.os.Build
import android.os.Bundle
import android.text.Editable
import android.text.TextWatcher
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.widget.ArrayAdapter
import android.widget.EditText
import android.widget.GridLayout
import android.widget.ImageButton
import android.widget.LinearLayout
import android.widget.SeekBar
import android.widget.Spinner
import android.widget.TextView
import android.widget.Toast
import androidx.appcompat.app.AppCompatActivity
import androidx.core.view.children
import androidx.core.view.ViewCompat
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import com.google.android.material.button.MaterialButton
import com.google.android.material.card.MaterialCardView
import com.google.android.material.switchmaterial.SwitchMaterial
import java.util.Locale
import kotlin.math.pow
import kotlin.math.roundToInt

class PeqActivity : AppCompatActivity() {
    private data class BandControls(
        val card: MaterialCardView,
        val selectButton: MaterialButton,
        val frequencyLabel: TextView,
        val gainLabel: TextView,
        val filterGrid: GridLayout,
        val gainSlider: SeekBar,
        val gainInput: EditText,
        val frequencyInput: EditText,
        val qInput: EditText,
        var binding: Boolean = false,
    )

    private val preferences by lazy {
        getSharedPreferences(PREFERENCES_NAME, MODE_PRIVATE)
    }
    private val bands = mutableListOf<PeqBandModel>()
    private val bandControls = mutableListOf<BandControls>()
    private lateinit var presetSpinner: Spinner
    private lateinit var curveView: PeqCurveView
    private lateinit var globalGainSlider: SeekBar
    private lateinit var globalGainInput: EditText
    private var selectedPreset = PRESET_CUSTOM
    private var activeBandIndex = 0
    private var globalGainDb = 0f
    private var updatingPreset = false
    private var bindingGlobalGain = false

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

        findViewById<ImageButton>(R.id.peq_back).setOnClickListener { finish() }
        val enabled = findViewById<SwitchMaterial>(R.id.peq_enabled)
        val controlsContainer = findViewById<ViewGroup>(R.id.peq_controls_container)
        enabled.isChecked = preferences.getBoolean(PREF_PEQ_ENABLED, false)
        enabled.setOnCheckedChangeListener { _, checked ->
            preferences.edit().putBoolean(PREF_PEQ_ENABLED, checked).apply()
            updateControlsEnabled(controlsContainer, checked)
        }

        loadSavedValues()
        presetSpinner = findViewById(R.id.peq_preset)
        setupPresetSpinner()
        curveView = findViewById(R.id.peq_curve)
        curveView.setBands(bands, activeBandIndex)
        curveView.setGlobalGain(globalGainDb)
        curveView.onBandChanged = { index, band ->
            bands[index] = band
            persistBand(band)
            bindBand(index)
            markCustomPreset()
        }
        curveView.onActiveBandChanged = { index ->
            activeBandIndex = index
            updateActiveBandUi()
        }

        setupGlobalGain()
        setupBands()
        findViewById<MaterialButton>(R.id.peq_reset).setOnClickListener {
            applyPreset(PRESET_FLAT)
        }
        findViewById<MaterialButton>(R.id.peq_save_preset).setOnClickListener {
            saveAllValues()
            setPreset(PRESET_CUSTOM)
            Toast.makeText(this, R.string.preset_saved, Toast.LENGTH_SHORT).show()
        }
        updateControlsEnabled(controlsContainer, enabled.isChecked)
    }

    private fun loadSavedValues() {
        globalGainDb = preferences.getFloat(PREF_PEQ_PREAMP, 0f).coerceIn(MIN_DB, MAX_DB)
        bands.clear()
        bands += PeqBandModel.DEFAULT_BANDS.map { defaults ->
            val legacyIndex = defaults.index - 1
            val filter = preferences.getString(
                peqBandFilterKey(defaults.index),
                FilterType.P.name,
            )?.let { saved -> FilterType.entries.firstOrNull { it.name == saved } }
                ?: FilterType.P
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
        val labels = resources.getStringArray(R.array.peq_presets)
        presetSpinner.adapter = ArrayAdapter(
            this,
            android.R.layout.simple_spinner_item,
            labels,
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

    private fun setupGlobalGain() {
        globalGainSlider = findViewById(R.id.peq_preamp)
        globalGainInput = findViewById(R.id.peq_preamp_value)
        globalGainSlider.max = GLOBAL_GAIN_STEPS
        bindGlobalGain()
        globalGainSlider.setOnSeekBarChangeListener(object : SeekBar.OnSeekBarChangeListener {
            override fun onProgressChanged(seekBar: SeekBar?, progress: Int, fromUser: Boolean) {
                if (!fromUser) return
                globalGainDb = (progress / 10f - 12f).coerceIn(MIN_DB, MAX_DB)
                bindingGlobalGain = true
                globalGainInput.setText(formatDb(globalGainDb))
                bindingGlobalGain = false
                persistGlobalGain()
            }

            override fun onStartTrackingTouch(seekBar: SeekBar?) = Unit
            override fun onStopTrackingTouch(seekBar: SeekBar?) = Unit
        })
        globalGainInput.addTextChangedListener(object : TextWatcher {
            override fun beforeTextChanged(s: CharSequence?, start: Int, count: Int, after: Int) = Unit
            override fun onTextChanged(s: CharSequence?, start: Int, before: Int, count: Int) {
                if (bindingGlobalGain) return
                s?.toString()?.toFloatOrNull()?.let { value ->
                    setGlobalGain(value.coerceIn(MIN_DB, MAX_DB), updateInput = false)
                }
            }
            override fun afterTextChanged(s: Editable?) = Unit
        })
        globalGainInput.setOnFocusChangeListener { _, hasFocus ->
            if (!hasFocus) bindGlobalGain()
        }
        globalGainInput.setOnEditorActionListener { _, _, _ ->
            globalGainInput.clearFocus()
            true
        }
    }

    private fun setupBands() {
        val container = findViewById<LinearLayout>(R.id.peq_band_container)
        val inflater = LayoutInflater.from(this)
        bands.forEachIndexed { index, band ->
            val card = inflater.inflate(R.layout.item_peq_band, container, false)
                as MaterialCardView
            container.addView(card)
            val controls = BandControls(
                card = card,
                selectButton = card.findViewById(R.id.peq_band_select),
                frequencyLabel = card.findViewById(R.id.peq_band_frequency_label),
                gainLabel = card.findViewById(R.id.peq_band_gain_label),
                filterGrid = card.findViewById(R.id.peq_band_filter_grid),
                gainSlider = card.findViewById(R.id.peq_band_gain_slider),
                gainInput = card.findViewById(R.id.peq_band_gain_input),
                frequencyInput = card.findViewById(R.id.peq_band_frequency_input),
                qInput = card.findViewById(R.id.peq_band_q_input),
            )
            bandControls += controls
            buildFilterButtons(index, controls)
            setupBandListeners(index, controls)
            bindBand(index)
        }
        updateActiveBandUi()
    }

    private fun buildFilterButtons(index: Int, controls: BandControls) {
        controls.filterGrid.removeAllViews()
        FilterType.entries.forEachIndexed { filterIndex, filter ->
            val button = TextView(this).apply {
                text = filter.label
                textSize = 10f
                gravity = android.view.Gravity.CENTER
                isClickable = true
                isFocusable = true
                setPadding(0, 0, 0, 0)
                setOnClickListener {
                    updateBand(index, bands[index].copy(filterType = filter))
                }
            }
            val params = GridLayout.LayoutParams(
                GridLayout.spec(filterIndex / FILTER_COLUMNS),
                GridLayout.spec(filterIndex % FILTER_COLUMNS),
            ).apply {
                width = dp(38)
                height = dp(34)
                setMargins(dp(2), dp(2), dp(2), dp(2))
            }
            controls.filterGrid.addView(button, params)
        }
    }

    private fun setupBandListeners(index: Int, controls: BandControls) {
        controls.selectButton.setOnClickListener { setActiveBand(index) }
        controls.gainSlider.max = BAND_GAIN_STEPS
        controls.gainSlider.setOnSeekBarChangeListener(object : SeekBar.OnSeekBarChangeListener {
            override fun onProgressChanged(seekBar: SeekBar?, progress: Int, fromUser: Boolean) {
                if (fromUser) {
                    updateBand(index, bands[index].copy(gainDb = progress / 10f - 12f))
                }
            }
            override fun onStartTrackingTouch(seekBar: SeekBar?) = Unit
            override fun onStopTrackingTouch(seekBar: SeekBar?) = Unit
        })

        controls.card.findViewById<View>(R.id.peq_band_gain_down).setOnClickListener {
            updateBand(index, bands[index].copy(gainDb = bands[index].gainDb - 0.1f))
        }
        controls.card.findViewById<View>(R.id.peq_band_gain_up).setOnClickListener {
            updateBand(index, bands[index].copy(gainDb = bands[index].gainDb + 0.1f))
        }
        controls.card.findViewById<View>(R.id.peq_band_frequency_down).setOnClickListener {
            updateBand(
                index,
                bands[index].copy(freqHz = bands[index].freqHz / FREQUENCY_STEP),
            )
        }
        controls.card.findViewById<View>(R.id.peq_band_frequency_up).setOnClickListener {
            updateBand(
                index,
                bands[index].copy(freqHz = bands[index].freqHz * FREQUENCY_STEP),
            )
        }
        controls.card.findViewById<View>(R.id.peq_band_q_down).setOnClickListener {
            updateBand(index, bands[index].copy(qFactor = bands[index].qFactor - 0.1f))
        }
        controls.card.findViewById<View>(R.id.peq_band_q_up).setOnClickListener {
            updateBand(index, bands[index].copy(qFactor = bands[index].qFactor + 0.1f))
        }

        setupNumericInput(controls.gainInput, controls) { text ->
            text.toFloatOrNull()?.let {
                updateBand(index, bands[index].copy(gainDb = it), controls.gainInput)
            }
        }
        setupNumericInput(controls.frequencyInput, controls) { text ->
            text.toFloatOrNull()?.let {
                updateBand(index, bands[index].copy(freqHz = it), controls.frequencyInput)
            }
        }
        setupNumericInput(controls.qInput, controls) { text ->
            text.toFloatOrNull()?.let {
                updateBand(index, bands[index].copy(qFactor = it), controls.qInput)
            }
        }
    }

    private fun setupNumericInput(
        input: EditText,
        controls: BandControls,
        onValueChanged: (String) -> Unit,
    ) {
        input.addTextChangedListener(object : TextWatcher {
            override fun beforeTextChanged(s: CharSequence?, start: Int, count: Int, after: Int) = Unit
            override fun onTextChanged(s: CharSequence?, start: Int, before: Int, count: Int) {
                if (!controls.binding) onValueChanged(s?.toString().orEmpty())
            }
            override fun afterTextChanged(s: Editable?) = Unit
        })
        input.setOnFocusChangeListener { _, hasFocus ->
            if (!hasFocus) {
                val index = bandControls.indexOf(controls)
                if (index >= 0) bindBand(index)
            }
        }
        input.setOnEditorActionListener { _, _, _ ->
            input.clearFocus()
            true
        }
    }

    private fun updateBand(
        index: Int,
        updated: PeqBandModel,
        preserveInput: EditText? = null,
    ) {
        if (index !in bands.indices) return
        bands[index] = updated.copy(
            gainDb = updated.gainDb.coerceIn(MIN_DB, MAX_DB),
            freqHz = updated.freqHz.coerceIn(MIN_FREQUENCY, MAX_FREQUENCY),
            qFactor = updated.qFactor.coerceIn(MIN_Q, MAX_Q),
        )
        persistBand(bands[index])
        bindBand(index, preserveInput)
        curveView.setBands(bands, activeBandIndex)
        markCustomPreset()
    }

    private fun bindBand(index: Int, preserveInput: EditText? = null) {
        if (index !in bands.indices || index !in bandControls.indices) return
        val band = bands[index]
        val controls = bandControls[index]
        controls.binding = true
        controls.selectButton.text = band.index.toString()
        controls.frequencyLabel.text = formatFrequencyLabel(band.freqHz)
        controls.gainLabel.text = formatDb(band.gainDb)
        controls.gainSlider.progress = ((band.gainDb + 12f) * 10f).roundToInt()
            .coerceIn(0, BAND_GAIN_STEPS)
        if (preserveInput !== controls.gainInput) {
            controls.gainInput.setText(formatDecimal(band.gainDb, 1))
        }
        if (preserveInput !== controls.frequencyInput) {
            controls.frequencyInput.setText(formatDecimal(band.freqHz, 0))
        }
        if (preserveInput !== controls.qInput) {
            controls.qInput.setText(formatDecimal(band.qFactor, 1))
        }
        controls.filterGrid.children.forEachIndexed { filterIndex, view ->
            val selected = FilterType.entries[filterIndex] == band.filterType
            (view as TextView).apply {
                setTextColor(getColor(if (selected) R.color.white else R.color.text_secondary))
                backgroundTintList = ColorStateList.valueOf(
                    getColor(if (selected) R.color.accent else R.color.surface),
                )
            }
        }
        controls.binding = false
    }

    private fun setActiveBand(index: Int) {
        if (index !in bands.indices) return
        activeBandIndex = index
        curveView.setActiveBand(index)
        updateActiveBandUi()
    }

    private fun updateActiveBandUi() {
        bandControls.forEachIndexed { index, controls ->
            val active = index == activeBandIndex
            controls.card.strokeColor = getColor(
                if (active) R.color.accent_cyan else R.color.surface_outline,
            )
            controls.selectButton.apply {
                backgroundTintList = ColorStateList.valueOf(
                    getColor(if (active) R.color.accent else R.color.surface),
                )
                strokeColor = ColorStateList.valueOf(
                    getColor(if (active) R.color.accent_cyan else R.color.surface_outline),
                )
                setTextColor(getColor(R.color.white))
                contentDescription = getString(R.string.peq_band_number, bands[index].index)
            }
        }
    }

    private fun bindGlobalGain() {
        bindingGlobalGain = true
        globalGainSlider.progress = ((globalGainDb + 12f) * 10f).roundToInt()
            .coerceIn(0, GLOBAL_GAIN_STEPS)
        globalGainInput.setText(formatDb(globalGainDb))
        bindingGlobalGain = false
    }

    private fun setGlobalGain(gain: Float, updateInput: Boolean = true) {
        globalGainDb = gain.coerceIn(MIN_DB, MAX_DB)
        if (updateInput) {
            bindGlobalGain()
        } else {
            bindingGlobalGain = true
            globalGainSlider.progress = ((globalGainDb + 12f) * 10f).roundToInt()
                .coerceIn(0, GLOBAL_GAIN_STEPS)
            bindingGlobalGain = false
        }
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
        bindGlobalGain()
        bands.indices.forEach(::bindBand)
        curveView.setBands(bands, activeBandIndex)
        curveView.setGlobalGain(globalGainDb)
        setPreset(preset)
    }

    private fun markCustomPreset() {
        if (selectedPreset == PRESET_CUSTOM) return
        setPreset(PRESET_CUSTOM)
    }

    private fun setPreset(preset: Int) {
        selectedPreset = preset
        preferences.edit().putInt(PREF_PEQ_PRESET, preset).apply()
        updatingPreset = true
        presetSpinner.setSelection(preset, false)
        updatingPreset = false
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

    private fun formatDb(value: Float): String =
        String.format(Locale.ROOT, "%+.1f", value)

    private fun formatDecimal(value: Float, decimals: Int): String =
        String.format(Locale.ROOT, "%.${decimals}f", value)

    private fun formatFrequencyLabel(frequencyHz: Float): String =
        if (frequencyHz >= 1_000f) {
            String.format(Locale.ROOT, "%.1f kHz", frequencyHz / 1_000f)
        } else {
            String.format(Locale.ROOT, "%.0f Hz", frequencyHz)
        }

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
        const val FILTER_COLUMNS = 4
        val FREQUENCY_STEP = 2.0.pow(1.0 / 12.0).toFloat()

        fun peqBandGainKey(index: Int) = "peq_band_${index}_gain"
        fun peqBandQKey(index: Int) = "peq_band_${index}_q"
        fun peqBandFrequencyKey(index: Int) = "peq_band_${index}_freq_hz"
        fun peqBandFilterKey(index: Int) = "peq_band_${index}_filter_type"
    }
}
