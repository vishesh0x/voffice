package `in`.visheshraghuvanshi.voffice

import android.app.Application
import android.content.Context
import `in`.visheshraghuvanshi.voffice.core.Prefs

class VOfficeApp : Application() {
    lateinit var prefs: Prefs
    override fun onCreate() {
        super.onCreate()
        prefs = Prefs(this)
    }
}

val Context.prefs: Prefs get() = (applicationContext as VOfficeApp).prefs
