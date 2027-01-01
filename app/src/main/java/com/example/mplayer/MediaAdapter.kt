package com.example.mplayer

import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.graphics.Color
import android.graphics.drawable.GradientDrawable
import android.widget.ImageView
import android.widget.ProgressBar
import android.widget.TextView
import androidx.recyclerview.widget.RecyclerView
import java.util.concurrent.Executors
import java.util.concurrent.Future
import java.util.Locale

class MediaAdapter(
    private val onMediaClick: (Int) -> Unit,
    private val onFolderClick: (Int) -> Unit,
) : RecyclerView.Adapter<MediaAdapter.MediaViewHolder>() {
    private var folders: List<MediaFolderModel> = emptyList()
    private var allMediaList: List<MediaItemModel> = emptyList()
    private var progressByUri: Map<String, Long> = emptyMap()
    var filteredMediaList: List<MediaItemModel> = emptyList()
        private set
    private var isFolderMode = false
    var filteredFolders: List<MediaFolderModel> = emptyList()
        private set

    fun submitList(
        mediaItems: List<MediaItemModel>,
        query: String,
        isVideo: Boolean?,
    ) {
        allMediaList = mediaItems.toList()
        isFolderMode = false
        val normalizedQuery = query.trim()
        filteredMediaList = allMediaList.filter { item ->
            (isVideo == null || item.isVideo == isVideo) &&
                (normalizedQuery.isEmpty() || item.title.contains(normalizedQuery, ignoreCase = true))
        }
        notifyDataSetChanged()
    }

    fun submitFolders(folderList: List<MediaFolderModel>, query: String) {
        folders = folderList.toList()
        isFolderMode = true
        val normalizedQuery = query.trim()
        filteredFolders = folders.filter {
            normalizedQuery.isEmpty() || it.bucketName.contains(normalizedQuery, ignoreCase = true)
        }
        notifyDataSetChanged()
    }

    fun updateProgress(progress: Map<String, Long>, notify: Boolean = true) {
        progressByUri = progress
        if (notify) notifyDataSetChanged()
    }

    override fun getItemViewType(position: Int): Int = if (isFolderMode) VIEW_TYPE_FOLDER else VIEW_TYPE_MEDIA

    override fun onCreateViewHolder(parent: ViewGroup, viewType: Int): MediaViewHolder {
        val view = LayoutInflater.from(parent.context)
            .inflate(
                if (viewType == VIEW_TYPE_FOLDER) R.layout.item_folder else R.layout.item_media,
                parent,
                false,
            )
        return MediaViewHolder(view, viewType)
    }

    override fun onBindViewHolder(holder: MediaViewHolder, position: Int) {
        if (holder.viewType == VIEW_TYPE_FOLDER) {
            val folder = filteredFolders[position]
            val context = holder.itemView.context
            holder.title.text = folder.bucketName
            holder.details.text = context.resources.getQuantityString(
                R.plurals.folder_media_count,
                folder.mediaCount,
                folder.mediaCount,
            )
            val accentColor = context.getColor(FOLDER_ACCENTS[position % FOLDER_ACCENTS.size])
            holder.folderIcon?.apply {
                imageTintList = android.content.res.ColorStateList.valueOf(accentColor)
                background = GradientDrawable().apply {
                    shape = GradientDrawable.OVAL
                    setGradientType(GradientDrawable.RADIAL_GRADIENT)
                    setGradientCenter(0.5f, 0.5f)
                    setGradientRadius(24 * context.resources.displayMetrics.density)
                    setColors(
                        intArrayOf(
                            Color.argb(
                                110,
                                Color.red(accentColor),
                                Color.green(accentColor),
                                Color.blue(accentColor),
                            ),
                            Color.TRANSPARENT,
                        ),
                    )
                }
            }
            holder.itemView.setOnClickListener {
                val adapterPosition = holder.bindingAdapterPosition
                if (adapterPosition != RecyclerView.NO_POSITION) onFolderClick(adapterPosition)
            }
            return
        }

        val item = filteredMediaList[position]
        holder.title.text = item.title
        val type = holder.itemView.context.getString(
            if (item.isVideo) R.string.video else R.string.audio,
        )
        val savedPositionMs = progressByUri[item.uri.toString()] ?: 0L
        val displayedPositionMs = if (item.durationMs > 0L) {
            savedPositionMs.coerceAtMost(item.durationMs)
        } else {
            savedPositionMs
        }
        val durationText = if (savedPositionMs > 0L) {
            "${formatDuration(displayedPositionMs)} / ${formatDuration(item.durationMs)}"
        } else {
            formatDuration(item.durationMs)
        }
        holder.details.text = holder.itemView.context.getString(
            R.string.media_list_details,
            type,
            item.fileType,
            durationText,
        )
        holder.progressBar?.apply {
            visibility = if (savedPositionMs > 0L) View.VISIBLE else View.GONE
            progress = if (item.durationMs > 0L) {
                ((displayedPositionMs.toDouble() / item.durationMs.toDouble()) * max)
                    .toInt().coerceIn(0, max)
            } else {
                0
            }
        }
        bindThumbnail(holder, item)
        holder.itemView.setOnClickListener {
            val adapterPosition = holder.bindingAdapterPosition
            if (adapterPosition != RecyclerView.NO_POSITION) onMediaClick(adapterPosition)
        }
    }

    override fun getItemCount(): Int =
        if (isFolderMode) filteredFolders.size else filteredMediaList.size

    fun isShowingFolders(): Boolean = isFolderMode

    override fun onViewRecycled(holder: MediaViewHolder) {
        holder.thumbnailFuture?.cancel(true)
        holder.thumbnailFuture = null
        holder.thumbnail?.apply {
            tag = null
            setImageDrawable(null)
        }
        super.onViewRecycled(holder)
    }

    private fun bindThumbnail(holder: MediaViewHolder, item: MediaItemModel) {
        val imageView = holder.thumbnail ?: return
        holder.thumbnailFuture?.cancel(true)
        imageView.tag = item.uri.toString()
        showThumbnailPlaceholder(imageView, item.isVideo)
        val appContext = holder.itemView.context.applicationContext
        holder.thumbnailFuture = thumbnailExecutor.submit {
            val bitmap = MediaArtworkLoader.loadThumbnail(appContext, item.uri, item.isVideo)
            imageView.post {
                if (imageView.tag != item.uri.toString()) {
                    bitmap?.recycle()
                    return@post
                }
                if (bitmap == null) {
                    showThumbnailPlaceholder(imageView, item.isVideo)
                } else {
                    imageView.imageTintList = null
                    imageView.setImageBitmap(bitmap)
                }
            }
        }
    }

    private fun showThumbnailPlaceholder(imageView: ImageView, isVideo: Boolean) {
        imageView.setImageResource(
            if (isVideo) R.drawable.ic_video_placeholder else R.drawable.ic_orbit_planet,
        )
        imageView.imageTintList = android.content.res.ColorStateList.valueOf(
            imageView.context.getColor(
                if (isVideo) R.color.accent_cyan else R.color.text_secondary,
            ),
        )
    }

    private fun formatDuration(durationMs: Long): String {
        val totalSeconds = durationMs / 1_000
        val hours = totalSeconds / 3_600
        val minutes = totalSeconds / 60 % 60
        val seconds = totalSeconds % 60
        return if (hours > 0) {
            String.format(Locale.getDefault(), "%d:%02d:%02d", hours, minutes, seconds)
        } else {
            String.format(Locale.getDefault(), "%d:%02d", minutes, seconds)
        }
    }

    class MediaViewHolder(view: View, val viewType: Int) : RecyclerView.ViewHolder(view) {
        val title: TextView = view.findViewById(
            if (viewType == VIEW_TYPE_FOLDER) R.id.folder_name else R.id.media_title,
        )
        val details: TextView = view.findViewById(
            if (viewType == VIEW_TYPE_FOLDER) R.id.folder_media_count else R.id.media_details,
        )
        val progressBar: ProgressBar? =
            if (viewType == VIEW_TYPE_MEDIA) view.findViewById(R.id.media_progress) else null
        val thumbnail: ImageView? =
            if (viewType == VIEW_TYPE_MEDIA) view.findViewById(R.id.ivThumbnail) else null
        val folderIcon: ImageView? =
            if (viewType == VIEW_TYPE_FOLDER) view.findViewById(R.id.folder_icon) else null
        var thumbnailFuture: Future<*>? = null
    }

    companion object {
        private const val VIEW_TYPE_MEDIA = 0
        private const val VIEW_TYPE_FOLDER = 1
        private val FOLDER_ACCENTS = intArrayOf(
            R.color.folder_cyan,
            R.color.folder_pink,
            R.color.folder_orange,
            R.color.folder_green,
            R.color.folder_yellow,
        )
        private val thumbnailExecutor = Executors.newFixedThreadPool(3)
    }
}
