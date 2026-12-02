package com.langhost

import android.app.Application
import com.langhost.data.NotificationHelper
import com.langhost.data.update.UpdateCheckCoordinator

class LanGhostApp : Application() {
    internal val updateCoordinator by lazy { UpdateCheckCoordinator(this) }

    override fun onCreate() {
        super.onCreate()
        NotificationHelper.createChannel(this)
    }
}
