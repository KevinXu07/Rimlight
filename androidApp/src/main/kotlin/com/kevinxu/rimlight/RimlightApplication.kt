package com.kevinxu.rimlight

import android.app.Application
import com.kevinxu.rimlight.platform.AndroidPlatform

class RimlightApplication : Application() {
    override fun onCreate() {
        super.onCreate()
        AndroidPlatform.init(this)
    }
}
