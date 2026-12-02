package `in`.visheshraghuvanshi.voffice

import android.app.Application
import android.content.Context
import `in`.visheshraghuvanshi.voffice.core.Prefs
import `in`.visheshraghuvanshi.voffice.office.AndroidPictures
import `in`.visheshraghuvanshi.voffice.office.Pictures

class VOfficeApp : Application() {
    lateinit var prefs: Prefs
    override fun onCreate() {
        super.onCreate()
        Pictures.codec = AndroidPictures   // the shared document readers re-encode pictures through Android's decoders
        prefs = Prefs(this)
    }
}

val Context.prefs: Prefs get() = (applicationContext as VOfficeApp).prefs
