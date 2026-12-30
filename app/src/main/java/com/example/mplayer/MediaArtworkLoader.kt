package com.example.mplayer

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.media.MediaMetadataRetriever
import android.net.Uri
import android.os.Build
import android.provider.MediaStore
import android.util.Size
import java.io.ByteArrayOutputStream
import java.io.IOException

object MediaArtworkLoader {
    fun loadThumbnail(context: Context, uri: Uri, isVideo: Boolean): Bitmap? {
        val appContext = context.applicationContext
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            try {
                appContext.contentResolver.loadThumbnail(uri, Size(160, 160), null)
                    ?.let { return it }
            } catch (_: IOException) {
                // Fall back to embedded artwork or a video frame.
            } catch (_: RuntimeException) {
                // The media may have been removed or its provider may reject thumbnails.
            }
        }

        val retriever = MediaMetadataRetriever()
        return try {
            retriever.setDataSource(appContext, uri)
            if (isVideo) {
                retriever.getFrameAtTime(0L, MediaMetadataRetriever.OPTION_CLOSEST_SYNC)
            } else {
                retriever.embeddedPicture?.let { decodeBitmap(it, MAX_THUMBNAIL_SIZE) }
            }
        } catch (_: RuntimeException) {
            null
        } finally {
            try {
                retriever.release()
            } catch (_: RuntimeException) {
                Unit
            }
        }
    }

    fun extractArtworkData(context: Context, uri: Uri): ByteArray? {
        val bitmap = loadArtworkBitmap(context, uri, MAX_ARTWORK_SIZE) ?: return null
        return ByteArrayOutputStream().use { output ->
            if (bitmap.compress(Bitmap.CompressFormat.JPEG, 86, output)) output.toByteArray() else null
        }.also {
            if (!bitmap.isRecycled) bitmap.recycle()
        }
    }

    fun loadArtworkBitmap(context: Context, uri: Uri, maxSize: Int): Bitmap? {
        val embeddedArtwork = loadEmbeddedArtwork(context, uri, maxSize)
        if (embeddedArtwork != null) return embeddedArtwork
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            try {
                context.applicationContext.contentResolver
                    .loadThumbnail(uri, Size(maxSize, maxSize), null)
                    ?.let { return it }
            } catch (_: IOException) {
                // Continue with the MediaStore album-art URI.
            } catch (_: SecurityException) {
                // The provider may restrict thumbnail access.
            } catch (_: RuntimeException) {
                // Fall back when the provider cannot produce a thumbnail.
            }
        }
        return loadMediaStoreAlbumArtwork(context, uri, maxSize)
    }

    private fun loadEmbeddedArtwork(context: Context, uri: Uri, maxSize: Int): Bitmap? {
        val retriever = MediaMetadataRetriever()
        return try {
            retriever.setDataSource(context.applicationContext, uri)
            retriever.embeddedPicture?.let { decodeBitmap(it, maxSize) }
        } catch (_: RuntimeException) {
            null
        } finally {
            try {
                retriever.release()
            } catch (_: RuntimeException) {
                Unit
            }
        }
    }

    private fun loadMediaStoreAlbumArtwork(context: Context, uri: Uri, maxSize: Int): Bitmap? {
        val resolver = context.applicationContext.contentResolver
        val albumId = try {
            resolver.query(
                uri,
                arrayOf(MediaStore.Audio.AudioColumns.ALBUM_ID),
                null,
                null,
                null,
            )?.use { cursor ->
                val column = cursor.getColumnIndex(MediaStore.Audio.AudioColumns.ALBUM_ID)
                if (column >= 0 && cursor.moveToFirst()) cursor.getLong(column) else null
            }
        } catch (_: RuntimeException) {
            null
        } ?: return null
        if (albumId <= 0L) return null

        val volumeName = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            try {
                MediaStore.getVolumeName(uri)
            } catch (_: IllegalArgumentException) {
                "external"
            }
        } else {
            "external"
        }
        val volumeNames = listOf(volumeName, "external").distinct()
        volumeNames.forEach { volume ->
            val artworkUri = Uri.Builder()
                .scheme("content")
                .authority(MediaStore.AUTHORITY)
                .appendPath(volume)
                .appendPath("audio")
                .appendPath("albumart")
                .appendPath(albumId.toString())
                .build()
            try {
                resolver.openInputStream(artworkUri)?.use { input ->
                    decodeBitmap(input.readBytes(), maxSize)?.let { return it }
                }
            } catch (_: IOException) {
                // Continue to the next MediaStore volume.
            } catch (_: SecurityException) {
                // The provider may not expose album art for this volume.
            } catch (_: RuntimeException) {
                // The media may have been removed or its provider may reject album art.
            }
        }
        return null
    }

    fun loadAppLogo(context: Context, maxSize: Int): Bitmap? {
        val options = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        BitmapFactory.decodeResource(context.resources, R.drawable.ic_launcher_foreground, options)
        options.inSampleSize = sampleSize(options.outWidth, options.outHeight, maxSize)
        options.inJustDecodeBounds = false
        return BitmapFactory.decodeResource(context.resources, R.drawable.ic_launcher_foreground, options)
    }

    private fun decodeBitmap(data: ByteArray, maxSize: Int): Bitmap? {
        val options = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        BitmapFactory.decodeByteArray(data, 0, data.size, options)
        if (options.outWidth <= 0 || options.outHeight <= 0) return null
        options.inSampleSize = sampleSize(options.outWidth, options.outHeight, maxSize)
        options.inJustDecodeBounds = false
        return BitmapFactory.decodeByteArray(data, 0, data.size, options)
    }

    private fun sampleSize(width: Int, height: Int, maxSize: Int): Int {
        var sampleSize = 1
        while (width / sampleSize > maxSize * 2 || height / sampleSize > maxSize * 2) {
            sampleSize *= 2
        }
        return sampleSize
    }

    private const val MAX_THUMBNAIL_SIZE = 320
    private const val MAX_ARTWORK_SIZE = 512
}
