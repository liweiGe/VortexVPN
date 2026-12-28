package com.example

import android.app.Application
import com.example.data.local.VortexDatabase
import com.example.data.local.VpnPreferences
import com.example.data.network.LatencyTester
import com.example.data.repository.VortexRepository

class VortexApp : Application() {

    lateinit var repository: VortexRepository
        private set

    override fun onCreate() {
        super.onCreate()
        val database = VortexDatabase.getInstance(this)
        val preferences = VpnPreferences(this)
        repository = VortexRepository(
            dao = database.vortexDao(),
            preferences = preferences,
            latencyTester = LatencyTester(appContext = this)
        )
    }
}
