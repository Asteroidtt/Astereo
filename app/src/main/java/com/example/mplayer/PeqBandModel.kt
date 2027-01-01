package com.example.mplayer

enum class PeqFilterType(val labelResId: Int, val descriptionResId: Int) {
    P(R.string.peq_filter_peaking, R.string.peq_filter_peaking_hint),
    LS(R.string.peq_filter_low_shelf, R.string.peq_filter_low_shelf_hint),
    HS(R.string.peq_filter_high_shelf, R.string.peq_filter_high_shelf_hint),
    BP(R.string.peq_filter_band_pass, R.string.peq_filter_band_pass_hint),
    LP(R.string.peq_filter_low_pass, R.string.peq_filter_low_pass_hint),
    HP(R.string.peq_filter_high_pass, R.string.peq_filter_high_pass_hint),
    AP(R.string.peq_filter_all_pass, R.string.peq_filter_all_pass_hint),
}

data class PeqBandModel(
    val index: Int,
    val filterType: PeqFilterType = PeqFilterType.P,
    val gainDb: Float = 0f,
    val freqHz: Float,
    val qFactor: Float = 1f,
) {
    companion object {
        val DEFAULT_BANDS = listOf(
            40f,
            150f,
            320f,
            850f,
            1_450f,
            2_150f,
            3_350f,
            5_800f,
            9_000f,
            13_000f,
        ).mapIndexed { index, frequency ->
            PeqBandModel(index = index + 1, freqHz = frequency)
        }
    }
}
