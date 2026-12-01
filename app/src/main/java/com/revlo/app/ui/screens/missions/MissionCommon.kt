package com.revlo.app.ui.screens.missions

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Matrix
import android.net.Uri
import android.util.Base64
import android.util.Log
import androidx.activity.compose.BackHandler
import androidx.camera.core.CameraSelector
import androidx.camera.core.ImageCapture
import androidx.camera.core.ImageCaptureException
import androidx.camera.core.ImageProxy
import androidx.camera.core.Preview
import androidx.camera.lifecycle.ProcessCameraProvider
import androidx.camera.view.PreviewView
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.systemBarsPadding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.WbSunny
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.core.content.ContextCompat
import androidx.lifecycle.compose.LocalLifecycleOwner
import com.revlo.app.MainActivity
import com.revlo.app.RevloApp
import kotlinx.coroutines.launch
import com.revlo.app.alarm.AlarmRingService
import com.revlo.app.ui.KeepScreenOn
import com.revlo.app.ui.components.InkBadge
import com.revlo.app.ui.components.RevloButton
import com.revlo.app.ui.findActivity
import com.revlo.app.ui.theme.Palette
import com.revlo.app.ui.theme.Spacing
import com.revlo.app.ui.theme.Type
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withTimeoutOrNull
import java.io.ByteArrayOutputStream
import java.util.concurrent.ExecutorService
import java.util.concurrent.Executors
import kotlin.coroutines.resume

/**
 * Everything a real alarm dismissal needs: the screen stays on and Back does
 * nothing, so the mission can't be escaped. The ring service keeps ringing at
 * full volume until [silenceAlarm] is called on completion.
 */
@Composable
fun DismissalGuard(isDismissal: Boolean) {
    KeepScreenOn()
    BackHandler(enabled = isDismissal) { /* blocked until the mission is done */ }
}

/**
 * The mission is complete: stop the ringing and release the app (the active-mission
 * record is what forces every app open onto the mission). Call exactly once, on success.
 */
fun silenceAlarm(context: Context) {
    AlarmRingService.stop(context)
    val graph = (context.applicationContext as RevloApp).graph
    graph.scope.launch { graph.settings.clearActiveAlarm() }
}

/** After a dismissal, stop drawing over the lock screen. */
fun releaseLockScreen(context: Context) {
    (context.findActivity() as? MainActivity)?.showOverLockScreen(false)
}

@Composable
fun SuccessScreen(title: String, copy: String, onDone: () -> Unit) {
    val context = LocalContext.current
    Column(Modifier.fillMaxSize().background(Palette.bg).systemBarsPadding()) {
        Row(Modifier.fillMaxWidth().padding(vertical = Spacing.md), horizontalArrangement = Arrangement.Center, verticalAlignment = Alignment.CenterVertically) {
            Icon(Icons.Rounded.WbSunny, null, tint = Palette.text, modifier = Modifier.size(20.dp))
            Text("  Revlo", style = Type.heading)
        }
        Column(
            Modifier.weight(1f).fillMaxWidth().padding(horizontal = Spacing.xl),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(Spacing.md, Alignment.CenterVertically),
        ) {
            InkBadge(Icons.Rounded.Check, 104.dp, 52.dp)
            Text(title, style = Type.title, textAlign = TextAlign.Center, modifier = Modifier.padding(top = Spacing.lg))
            Text(copy, style = Type.body.copy(color = Palette.textMuted), textAlign = TextAlign.Center)
        }
        Box(Modifier.padding(Spacing.lg)) {
            RevloButton("Done", { releaseLockScreen(context); onDone() })
        }
    }
}

// --- Camera ---------------------------------------------------------------------

/** Live camera preview bound to an [ImageCapture] use case. */
@Composable
fun CameraPreview(front: Boolean, imageCapture: ImageCapture, modifier: Modifier = Modifier) {
    val context = LocalContext.current
    val lifecycleOwner = LocalLifecycleOwner.current
    val previewView = remember { PreviewView(context).apply { scaleType = PreviewView.ScaleType.FILL_CENTER } }

    DisposableEffect(front, lifecycleOwner) {
        val future = ProcessCameraProvider.getInstance(context)
        var provider: ProcessCameraProvider? = null
        future.addListener({
            try {
                provider = future.get()
                val preview = Preview.Builder().build().also { it.setSurfaceProvider(previewView.surfaceProvider) }
                val selector = if (front) CameraSelector.DEFAULT_FRONT_CAMERA else CameraSelector.DEFAULT_BACK_CAMERA
                provider?.unbindAll()
                provider?.bindToLifecycle(lifecycleOwner, selector, preview, imageCapture)
            } catch (e: Exception) {
                Log.e("RevloCamera", "camera bind failed", e)
            }
        }, ContextCompat.getMainExecutor(context))
        onDispose { provider?.unbindAll() }
    }
    AndroidView({ previewView }, modifier)
}

fun newImageCapture(): ImageCapture =
    ImageCapture.Builder().setCaptureMode(ImageCapture.CAPTURE_MODE_MINIMIZE_LATENCY).build()

val cameraExecutor: ExecutorService by lazy { Executors.newSingleThreadExecutor() }

data class Shot(val bitmap: Bitmap, val base64: String)

/**
 * Takes one frame, rotated upright, scaled to fit 512px (OpenAI "low" detail only
 * reads 512px anyway) and JPEG-compressed — ~30-60KB instead of a multi-MB photo.
 */
suspend fun ImageCapture.captureShot(timeoutMs: Long = 4000): Shot? = withTimeoutOrNull(timeoutMs) {
    suspendCancellableCoroutine { cont ->
        takePicture(cameraExecutor, object : ImageCapture.OnImageCapturedCallback() {
            override fun onCaptureSuccess(image: ImageProxy) {
                val shot = runCatching {
                    val raw = image.toBitmap()
                    val rotated = raw.rotate(image.imageInfo.rotationDegrees)
                    rotated.toShot()
                }.getOrNull()
                image.close()
                if (cont.isActive) cont.resume(shot)
            }

            override fun onError(exception: ImageCaptureException) {
                Log.w("RevloCamera", "capture failed: ${exception.message}")
                if (cont.isActive) cont.resume(null)
            }
        })
    }
}

private fun Bitmap.rotate(degrees: Int): Bitmap {
    if (degrees == 0) return this
    val m = Matrix().apply { postRotate(degrees.toFloat()) }
    return Bitmap.createBitmap(this, 0, 0, width, height, m, true)
}

fun Bitmap.toShot(maxDim: Int = 512, quality: Int = 60): Shot {
    val scale = maxDim.toFloat() / maxOf(width, height)
    val scaled = if (scale < 1f) Bitmap.createScaledBitmap(this, (width * scale).toInt(), (height * scale).toInt(), true) else this
    val out = ByteArrayOutputStream()
    scaled.compress(Bitmap.CompressFormat.JPEG, quality, out)
    return Shot(scaled, Base64.encodeToString(out.toByteArray(), Base64.NO_WRAP))
}

/** Decodes a picked image, downsampled so huge photos don't blow memory. */
fun decodeUri(context: Context, uri: Uri, maxDim: Int = 1024): Bitmap? = runCatching {
    val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
    context.contentResolver.openInputStream(uri)?.use { BitmapFactory.decodeStream(it, null, bounds) }
    var sample = 1
    while (maxOf(bounds.outWidth, bounds.outHeight) / (sample * 2) >= maxDim) sample *= 2
    val opts = BitmapFactory.Options().apply { inSampleSize = sample }
    context.contentResolver.openInputStream(uri)?.use { BitmapFactory.decodeStream(it, null, opts) }
}.getOrNull()
