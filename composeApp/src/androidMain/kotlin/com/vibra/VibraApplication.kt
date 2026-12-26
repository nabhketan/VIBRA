package com.vibra

import android.app.Application
import com.vibra.shared.di.commonModule
import com.vibra.shared.di.platformModule
import org.koin.android.ext.koin.androidContext
import org.koin.core.context.startKoin

class VibraApplication : Application() {
    override fun onCreate() {
        super.onCreate()
        startKoin {
            androidContext(this@VibraApplication)
            modules(commonModule, platformModule())
        }
    }
}
