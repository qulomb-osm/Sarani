package com.example

import android.app.Application
import com.example.data.local.StreetMapperDatabase
import com.example.data.preferences.CaptureSettingsStore
import com.example.data.repository.StreetMapperRepository
import com.example.export.JosmZipExporter
import org.mapsforge.map.android.graphics.AndroidGraphicFactory

class StreetMapperApplication : Application() {

    override fun onCreate() {
        super.onCreate()
        AndroidGraphicFactory.createInstance(this)
    }

    val database: StreetMapperDatabase by lazy {
        StreetMapperDatabase.getInstance(this)
    }

    val settingsStore: CaptureSettingsStore by lazy {
        CaptureSettingsStore(this)
    }

    val repository: StreetMapperRepository by lazy {
        StreetMapperRepository(
            context = this,
            dao = database.streetMapperDao(),
            settingsStore = settingsStore
        )
    }

    val josmExporter: JosmZipExporter by lazy {
        JosmZipExporter(this)
    }
}
