package `in`.visheshraghuvanshi.documents.core

import android.content.Context
import android.content.pm.PackageManager

object Device {
    /** A desktop-class device: a PC running Android, or a Chromebook. Phones and tablets (even in a desktop mode) are not matched. */
    fun isDesktop(ctx: Context): Boolean {
        val pm = ctx.packageManager
        return pm.hasSystemFeature(PackageManager.FEATURE_PC) || pm.hasSystemFeature("org.chromium.arc") || pm.hasSystemFeature("org.chromium.arc.device_management")
    }

    /** The scanner is offered on phones and tablets, and on desktops only when the user turned it on in Settings. */
    fun scanAvailable(ctx: Context, s: Settings): Boolean = !isDesktop(ctx) || s.scanOnDesktop
}
