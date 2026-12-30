package com.example.mplayer

import android.net.Uri

data class MediaItemModel(
    val uri: Uri,
    val title: String,
    val fileType: String,
    val mimeType: String?,
    val durationMs: Long,
    val isVideo: Boolean,
    val bucketId: String,
    val bucketName: String,
)
