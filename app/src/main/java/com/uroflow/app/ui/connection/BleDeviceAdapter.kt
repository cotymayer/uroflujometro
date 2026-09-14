package com.uroflow.app.ui.connection

import android.annotation.SuppressLint
import android.view.LayoutInflater
import android.view.ViewGroup
import androidx.core.content.ContextCompat
import androidx.recyclerview.widget.DiffUtil
import androidx.recyclerview.widget.ListAdapter
import androidx.recyclerview.widget.RecyclerView
import com.uroflow.app.R
import com.uroflow.app.ble.BleScanResult
import com.uroflow.app.databinding.ItemBleDeviceBinding

class BleDeviceAdapter(
    private val onDeviceClick: (BleScanResult) -> Unit
) : ListAdapter<BleScanResult, BleDeviceAdapter.ViewHolder>(DIFF_CALLBACK) {

    /** Address del dispositivo al que se está intentando conectar, si hay alguno. */
    var connectingAddress: String? = null
        set(value) {
            field = value
            notifyDataSetChanged()
        }

    override fun onCreateViewHolder(parent: ViewGroup, viewType: Int): ViewHolder {
        val binding = ItemBleDeviceBinding.inflate(LayoutInflater.from(parent.context), parent, false)
        return ViewHolder(binding)
    }

    override fun onBindViewHolder(holder: ViewHolder, position: Int) {
        holder.bind(getItem(position), connectingAddress)
    }

    inner class ViewHolder(private val binding: ItemBleDeviceBinding) :
        RecyclerView.ViewHolder(binding.root) {

        @SuppressLint("MissingPermission")
        fun bind(result: BleScanResult, connectingAddress: String?) {
            val context = binding.root.context
            binding.textDeviceName.text = result.device.name ?: context.getString(R.string.unknown_device)
            binding.textRssi.text = context.getString(R.string.rssi_value, result.rssi)

            val isConnecting = result.device.address == connectingAddress
            binding.dotStatus.background.mutate().setTint(
                ContextCompat.getColor(
                    context,
                    if (isConnecting) R.color.color_accent else R.color.color_primary
                )
            )

            binding.root.isEnabled = connectingAddress == null
            binding.root.setOnClickListener {
                if (connectingAddress == null) onDeviceClick(result)
            }
        }
    }

    companion object {
        private val DIFF_CALLBACK = object : DiffUtil.ItemCallback<BleScanResult>() {
            override fun areItemsTheSame(oldItem: BleScanResult, newItem: BleScanResult) =
                oldItem.device.address == newItem.device.address

            override fun areContentsTheSame(oldItem: BleScanResult, newItem: BleScanResult) =
                oldItem == newItem
        }
    }
}
