package `in`.visheshraghuvanshi.documents

import android.app.Application
import android.content.Context
import `in`.visheshraghuvanshi.documents.core.Prefs

class DocumentsApp : Application() {
    lateinit var prefs: Prefs
    override fun onCreate() {
        super.onCreate()
        prefs = Prefs(this)
    }
}

val Context.prefs: Prefs get() = (applicationContext as DocumentsApp).prefs
