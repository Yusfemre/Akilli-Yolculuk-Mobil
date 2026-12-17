package com.bluetech.smartcharge.data

import android.content.Context
import android.content.Intent
import android.net.Uri
import android.widget.Toast

object ChargerFinder {

    fun openNearbyChargers(context: Context, dcFastOnly: Boolean = false) {
        val query = if (dcFastOnly) "DC hızlı şarj istasyonu" else "elektrikli araç şarj istasyonu"
        openQuery(context, query)
    }

    fun openQuery(context: Context, query: String) {
        try {
            val uri = Uri.parse("geo:0,0?q=" + Uri.encode(query))
            context.startActivity(Intent.ACTION_VIEW.let { Intent(it, uri) })
        } catch (_: Exception) {
            Toast.makeText(context, "Cihazda harita uygulaması bulunamadı.", Toast.LENGTH_SHORT).show()
        }
    }
}
