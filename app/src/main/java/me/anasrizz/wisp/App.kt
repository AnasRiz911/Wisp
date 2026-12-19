package me.anasrizz.wisp

import android.app.Application

class App : Application() {
    override fun onCreate() { super.onCreate(); Ui.load(this); Updates.cleanUp(this) }
}
