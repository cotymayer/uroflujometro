package com.uroflow.app.ui.history

import android.view.LayoutInflater
import android.view.ViewGroup
import androidx.recyclerview.widget.DiffUtil
import androidx.recyclerview.widget.ListAdapter
import androidx.recyclerview.widget.RecyclerView
import com.uroflow.app.R
import com.uroflow.app.data.model.Study
import com.uroflow.app.databinding.ItemStudyBinding
import com.uroflow.app.utils.ChipUtils
import com.uroflow.app.utils.Formatters

class StudyAdapter(
    private val onStudyClick: (Study) -> Unit
) : ListAdapter<Study, StudyAdapter.ViewHolder>(DIFF_CALLBACK) {

    override fun onCreateViewHolder(parent: ViewGroup, viewType: Int): ViewHolder {
        val binding = ItemStudyBinding.inflate(LayoutInflater.from(parent.context), parent, false)
        return ViewHolder(binding)
    }

    override fun onBindViewHolder(holder: ViewHolder, position: Int) {
        holder.bind(getItem(position))
    }

    inner class ViewHolder(private val binding: ItemStudyBinding) : RecyclerView.ViewHolder(binding.root) {
        fun bind(study: Study) {
            val context = binding.root.context
            binding.textStudyDate.text = Formatters.formatDateShort(study.fechaHora)
            binding.textStudyDetails.text = context.getString(
                R.string.study_summary_format,
                Formatters.formatMl(study.volumenTotal),
                Formatters.formatSeconds(study.tvoid)
            )
            val qmaxText = context.getString(R.string.label_qmax_value, "%.1f".format(study.qmax))
            val colorRes = if (study.clasificacion == com.uroflow.app.data.model.Clasificacion.NORMAL) {
                R.color.color_accent
            } else {
                R.color.color_warning
            }
            ChipUtils.styleChip(binding.chipStudyQmax, qmaxText, colorRes)

            binding.root.setOnClickListener { onStudyClick(study) }
        }
    }

    companion object {
        private val DIFF_CALLBACK = object : DiffUtil.ItemCallback<Study>() {
            override fun areItemsTheSame(oldItem: Study, newItem: Study) = oldItem.id == newItem.id
            override fun areContentsTheSame(oldItem: Study, newItem: Study) = oldItem == newItem
        }
    }
}
