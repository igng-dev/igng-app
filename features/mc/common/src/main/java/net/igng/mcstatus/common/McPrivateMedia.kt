package net.igng.mcstatus.common

import android.widget.MediaController
import android.widget.VideoView
import androidx.compose.foundation.layout.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import coil3.compose.AsyncImage
import coil3.request.CachePolicy
import coil3.request.ImageRequest
import java.io.File
import java.util.UUID
import net.igng.core.designsystem.*

/** No bearer token is passed to a media player. Use an authenticated download in app-private cache. */
@Composable
fun McPrivateMedia(label: String, mime: String, download: suspend (File) -> Unit) {
    var opened by remember { mutableStateOf(false) }
    val context = LocalContext.current
    IgngButton(label, { opened = true }, style = IgngButtonStyle.Secondary, compact = true)
    if (opened) IgngDetailSheet({ opened = false }, label) {
        val file = remember { File(context.cacheDir, "mc-preview-${UUID.randomUUID()}") }
        DisposableEffect(file) { onDispose { file.delete() } }
        McLoad(file, {
            try {
                download(file)
                file
            } catch (e: Exception) {
                file.delete()
                throw e
            }
        }) {
            if (mime.startsWith("image")) AsyncImage(
                ImageRequest.Builder(context).data(file).diskCachePolicy(CachePolicy.DISABLED)
                    .memoryCachePolicy(CachePolicy.DISABLED).build(),
                contentDescription = label, modifier = Modifier.fillMaxWidth().heightIn(max = 520.dp),
            ) else {
                var failed by remember { mutableStateOf(false) }
                if (failed) McCaption("设备无法播放此格式")
                else AndroidView(factory = { ctx ->
                    VideoView(ctx).apply {
                        setMediaController(MediaController(ctx))
                        setOnErrorListener { _, _, _ -> failed = true; true }
                        setVideoPath(file.absolutePath)
                        start()
                    }
                }, modifier = Modifier.fillMaxWidth().height(260.dp), onRelease = { it.stopPlayback() })
            }
        }
    }
}
