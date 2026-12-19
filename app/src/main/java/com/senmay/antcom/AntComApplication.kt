package com.senmay.antcom

import android.app.Application
import com.senmay.antcom.di.AppContainer

class AntComApplication : Application() {
    lateinit var appContainer: AppContainer
        private set

    override fun onCreate() {
        super.onCreate()
        appContainer = AppContainer(this)
        appContainer.bluetoothAdapterStateReceiver.register(this)
    }

    override fun onTerminate() {
        appContainer.bleTransportController.stopAll()
        appContainer.bluetoothAdapterStateReceiver.unregister(this)
        super.onTerminate()
    }
}
