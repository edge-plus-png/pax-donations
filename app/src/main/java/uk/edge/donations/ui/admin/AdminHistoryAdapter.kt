package uk.edge.donations.ui.admin

import android.view.LayoutInflater
import android.view.ViewGroup
import androidx.recyclerview.widget.DiffUtil
import androidx.recyclerview.widget.ListAdapter
import androidx.recyclerview.widget.RecyclerView
import uk.edge.donations.databinding.ItemAdminHistoryBinding

class AdminHistoryAdapter : ListAdapter<AdminHistoryItem, AdminHistoryAdapter.HistoryViewHolder>(DiffCallback) {
    override fun onCreateViewHolder(parent: ViewGroup, viewType: Int): HistoryViewHolder {
        val binding = ItemAdminHistoryBinding.inflate(LayoutInflater.from(parent.context), parent, false)
        return HistoryViewHolder(binding)
    }

    override fun onBindViewHolder(holder: HistoryViewHolder, position: Int) {
        holder.bind(getItem(position))
    }

    class HistoryViewHolder(
        private val binding: ItemAdminHistoryBinding,
    ) : RecyclerView.ViewHolder(binding.root) {
        fun bind(item: AdminHistoryItem) {
            binding.titleText.text = item.title
            binding.subtitleText.text = item.subtitle
            binding.metaText.text = item.meta
        }
    }

    private object DiffCallback : DiffUtil.ItemCallback<AdminHistoryItem>() {
        override fun areItemsTheSame(oldItem: AdminHistoryItem, newItem: AdminHistoryItem): Boolean =
            oldItem.timestamp == newItem.timestamp &&
                oldItem.title == newItem.title &&
                oldItem.subtitle == newItem.subtitle

        override fun areContentsTheSame(oldItem: AdminHistoryItem, newItem: AdminHistoryItem): Boolean =
            oldItem == newItem
    }
}
