package `in`.visheshraghuvanshi.documents.ui

import android.net.Uri
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.ui.platform.LocalContext
import `in`.visheshraghuvanshi.documents.core.*

/** Publishes "where I am in this document" for Continue On (Android 17+). */
@Composable
fun HandoffEffect(uri: Uri?, kind: Kind, pos: Int, pos2: Int = 0) {
    val ctx = LocalContext.current
    LaunchedEffect(uri, pos, pos2) { if (uri != null) Handoff.publish(uri, ctx.queryMeta(uri).name, kind, pos, pos2) }
    DisposableEffect(uri) { onDispose { Handoff.clear(uri) } }
}
