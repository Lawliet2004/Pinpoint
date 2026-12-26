package com.pinpoint.app

import android.app.Application
import com.pinpoint.app.di.AppContainer
import com.tom_roush.pdfbox.android.PDFBoxResourceLoader

class PinpointApp : Application() {
    lateinit var container: AppContainer
        private set

    override fun onCreate() {
        super.onCreate()
        PDFBoxResourceLoader.init(applicationContext)
        container = AppContainer(applicationContext)
    }
}
