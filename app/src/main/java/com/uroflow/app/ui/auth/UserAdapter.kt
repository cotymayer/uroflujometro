package com.uroflow.app.ui.auth

import android.view.LayoutInflater
import android.view.ViewGroup
import androidx.recyclerview.widget.DiffUtil
import androidx.recyclerview.widget.ListAdapter
import androidx.recyclerview.widget.RecyclerView
import com.uroflow.app.R
import com.uroflow.app.data.model.Sexo
import com.uroflow.app.data.model.User
import com.uroflow.app.databinding.ItemUserBinding
import com.uroflow.app.utils.Formatters

class UserAdapter(
    private val onUserClick: (User) -> Unit
) : ListAdapter<User, UserAdapter.ViewHolder>(DIFF_CALLBACK) {

    override fun onCreateViewHolder(parent: ViewGroup, viewType: Int): ViewHolder {
        val binding = ItemUserBinding.inflate(LayoutInflater.from(parent.context), parent, false)
        return ViewHolder(binding)
    }

    override fun onBindViewHolder(holder: ViewHolder, position: Int) {
        holder.bind(getItem(position))
    }

    inner class ViewHolder(private val binding: ItemUserBinding) :
        RecyclerView.ViewHolder(binding.root) {

        fun bind(user: User) {
            val context = binding.root.context
            binding.textUserName.text = context.getString(
                R.string.user_full_name_format,
                user.nombre,
                user.apellido
            )
            val sexoLabel = if (user.sexo == Sexo.FEMENINO) {
                context.getString(R.string.radio_femenino)
            } else {
                context.getString(R.string.radio_masculino)
            }
            binding.textUserDetail.text = context.getString(
                R.string.user_detail_format,
                Formatters.calculateAge(user.fechaNacimiento),
                sexoLabel
            )
            binding.root.setOnClickListener { onUserClick(user) }
        }
    }

    companion object {
        private val DIFF_CALLBACK = object : DiffUtil.ItemCallback<User>() {
            override fun areItemsTheSame(oldItem: User, newItem: User) = oldItem.id == newItem.id
            override fun areContentsTheSame(oldItem: User, newItem: User) = oldItem == newItem
        }
    }
}
