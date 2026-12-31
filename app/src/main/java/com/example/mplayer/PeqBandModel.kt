package com.example.mplayer

enum class PeqFilterType(val label: String) {
    P("P"),
    LS("LS"),
    HS("HS"),
    BP("BP"),
    LP("LP"),
    HP("HP"),
    AP("AP"),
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
