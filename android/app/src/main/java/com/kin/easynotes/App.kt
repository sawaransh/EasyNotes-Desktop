package com.kin.easynotes

import android.app.Application
import dagger.hilt.android.HiltAndroidApp

@HiltAndroidApp
class App : Application() {
    @javax.inject.Inject lateinit var sync: com.kin.easynotes.sync.DesktopSync
}