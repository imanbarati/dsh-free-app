package com.example.data

import android.content.Context
import com.example.data.local.DshDatabase
import com.example.data.local.SettingsDataStore
import com.example.engine.UpstreamGatewayClient

/**
 * Lightweight manual dependency container sharing a single Repository, Room DB,
 * DataStore, UpstreamGatewayClient, and LocalForwardServer across ViewModels.
 */
object DshContainer {
    @Volatile
    private var repository: DshRepository? = null

    fun getRepository(context: Context): DshRepository {
        return repository ?: synchronized(this) {
            repository ?: run {
                val appContext = context.applicationContext
                val db = DshDatabase.getInstance(appContext)
                val settings = SettingsDataStore(appContext)
                val client = UpstreamGatewayClient()
                DshRepository(db.dshDao(), settings, client).also { repository = it }
            }
        }
    }
}
