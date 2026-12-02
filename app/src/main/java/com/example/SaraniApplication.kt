package com.example

import android.app.Application
import com.example.data.local.SaraniDatabase
import com.example.data.preferences.CaptureSettingsStore
import com.example.data.repository.SaraniRepository
import com.example.export.JosmZipExporter
import org.mapsforge.map.android.graphics.AndroidGraphicFactory

class SaraniApplication : Application() {

    override fun onCreate() {
        super.onCreate()
        AndroidGraphicFactory.createInstance(this)
    }

    val database: SaraniDatabase by lazy {
        SaraniDatabase.getInstance(this)
    }

    val settingsStore: CaptureSettingsStore by lazy {
        CaptureSettingsStore(this)
    }

    val repository: SaraniRepository by lazy {
        SaraniRepository(
            context = this,
            dao = database.saraniDao(),
            settingsStore = settingsStore
        )
    }

    val josmExporter: JosmZipExporter by lazy {
        JosmZipExporter(this)
    }
}
