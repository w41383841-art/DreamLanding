package com.dreamlanding.android

import android.app.Application
import android.content.Intent
import android.content.IntentFilter
import com.dreamlanding.android.data.ChatVoiceRepository
import com.dreamlanding.android.data.ConfigStore
import com.dreamlanding.android.data.DormantChatVoiceRepository
import com.dreamlanding.android.data.DreamApiClient
import com.dreamlanding.android.data.HomelandApiClient
import com.dreamlanding.android.data.HomelandImageCache
import com.dreamlanding.android.data.LocalCacheStore
import com.dreamlanding.android.data.RoleplayApiClient
import com.dreamlanding.android.services.SleepSignalReceiver

class DreamLandingApp : Application() {
    lateinit var config: ConfigStore
        private set
    lateinit var cache: LocalCacheStore
        private set
    lateinit var api: DreamApiClient
        private set
    lateinit var homelandApi: HomelandApiClient
        private set
    lateinit var roleplayApi: RoleplayApiClient
        private set
    lateinit var imageCache: HomelandImageCache
        private set
    val chatVoice: ChatVoiceRepository = DormantChatVoiceRepository()

    override fun onCreate() {
        super.onCreate()
        config = ConfigStore(this)
        cache = LocalCacheStore(this)
        api = DreamApiClient(config, cache)
        homelandApi = HomelandApiClient(config, cache)
        roleplayApi = RoleplayApiClient(config, cache)
        imageCache = HomelandImageCache(this)

        val filter = IntentFilter().apply {
            addAction(Intent.ACTION_SCREEN_OFF)
            addAction(Intent.ACTION_USER_PRESENT)
            addAction(Intent.ACTION_POWER_CONNECTED)
            addAction(Intent.ACTION_POWER_DISCONNECTED)
        }
        registerReceiver(SleepSignalReceiver(), filter)
    }
}
