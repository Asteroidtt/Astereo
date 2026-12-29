package com.example.mplayer

import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.widget.TextView
import androidx.recyclerview.widget.RecyclerView
import java.util.Locale

class MediaAdapter(
    private val onItemClick: (Int) -> Unit,
) : RecyclerView.Adapter<MediaAdapter.MediaViewHolder>() {
    private val items = mutableListOf<MediaItemModel>()

    fun submitList(mediaItems: List<MediaItemModel>) {
        items.clear()
        items.addAll(mediaItems)
        notifyDataSetChanged()
    }

    override fun onCreateViewHolder(parent: ViewGroup, viewType: Int): MediaViewHolder {
        val view = LayoutInflater.from(parent.context)
            .inflate(R.layout.item_media, parent, false)
        return MediaViewHolder(view)
    }

    override fun onBindViewHolder(holder: MediaViewHolder, position: Int) {
        val item = items[position]
        holder.title.text = item.title
        val type = holder.itemView.context.getString(
            if (item.isVideo) R.string.video else R.string.audio,
        )
        holder.details.text = holder.itemView.context.getString(
            R.string.media_list_details,
            type,
            item.fileType,
            formatDuration(item.durationMs),
        )
        holder.itemView.setOnClickListener { onItemClick(holder.bindingAdapterPosition) }
    }

    override fun getItemCount(): Int = items.size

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

    class MediaViewHolder(view: View) : RecyclerView.ViewHolder(view) {
        val title: TextView = view.findViewById(R.id.media_title)
        val details: TextView = view.findViewById(R.id.media_details)
    }
}
