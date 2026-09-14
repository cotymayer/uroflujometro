package com.uroflow.app.ble

object BleDataParser {

    fun parseWeight(data: ByteArray): Float? {
        return try {
            String(data, Charsets.UTF_8).trim().toFloat()
        } catch (e: NumberFormatException) {
            null
        }
    }
}
