package com.revlo.app.ui.screens.missions

import android.Manifest
import android.content.pm.PackageManager
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.systemBarsPadding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Image
import androidx.compose.material.icons.outlined.PhotoCamera
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
import com.revlo.app.data.AiError
import com.revlo.app.data.AiFacts
import com.revlo.app.data.Alarm
import com.revlo.app.data.Mission
import com.revlo.app.data.aiErrorMessage
import com.revlo.app.ui.LocalGraph
import com.revlo.app.ui.components.ButtonVariant
import com.revlo.app.ui.components.ErrorCard
import com.revlo.app.ui.components.Eyebrow
import com.revlo.app.ui.components.FactGrid
import com.revlo.app.ui.components.LockBar
import com.revlo.app.ui.components.MissionHeader
import com.revlo.app.ui.components.OfflineNotice
import com.revlo.app.ui.components.RevloButton
import com.revlo.app.ui.components.RevloCard
import com.revlo.app.ui.theme.Palette
import com.revlo.app.ui.theme.Radius
import com.revlo.app.ui.theme.Spacing
import com.revlo.app.ui.theme.Type
import kotlinx.coroutines.launch

/** Object scan: photograph anything; one successful identification dismisses. */
@Composable
fun ScanMission(alarmId: String?, onDone: () -> Unit, onOfflineFallback: () -> Unit = {}) {
    val graph = LocalGraph.current
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val haptics = LocalHapticFeedback.current
    val isDismissal = alarmId != null
    var alarm by remember { mutableStateOf<Alarm?>(null) }
    LaunchedEffect(alarmId) { alarmId?.let { alarm = graph.alarmRepository.get(it) } }
    DismissalGuard(isDismissal)
    val online by graph.network.online.collectAsState(initial = true)

    var hasCamera by remember {
        mutableStateOf(ContextCompat.checkSelfPermission(context, Manifest.permission.CAMERA) == PackageManager.PERMISSION_GRANTED)
    }
    val cameraLauncher = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { hasCamera = it }
    val imageCapture = remember { newImageCapture() }
    val startedAt = remember { System.currentTimeMillis() }

    var shot by remember { mutableStateOf<Shot?>(null) }
    var loading by remember { mutableStateOf(false) }
    var result by remember { mutableStateOf<AiFacts?>(null) }
    var error by remember { mutableStateOf<String?>(null) }
    var dismissed by remember { mutableStateOf(false) }

    fun analyse(s: Shot, uri: String?) {
        shot = s; result = null; error = null; loading = true
        scope.launch {
            val r = graph.ai.scanImage(s.base64)
            val found = r.value
            if (found != null) {
                result = found
                graph.history.addScan(uri, found.title, found.detail, found.facts)
                if (alarmId != null && !dismissed) {
                    dismissed = true
                    silenceAlarm(context)
                    graph.alarmRepository.recordDismissal(alarmId, Mission.SCAN, 1, ((System.currentTimeMillis() - startedAt) / 1000).toInt())
                }
                haptics.performHapticFeedback(HapticFeedbackType.LongPress)
            } else {
                error = if (r.error == AiError.BAD_RESPONSE) "Couldn't identify that. Try again with better light or a closer shot."
                else aiErrorMessage(r.error)
            }
            loading = false
        }
    }

    fun capture() {
        if (loading) return
        haptics.performHapticFeedback(HapticFeedbackType.LongPress)
        scope.launch {
            val s = imageCapture.captureShot()
            if (s != null) analyse(s, null) else error = "Camera failed to capture. Try again."
        }
    }

    val picker = rememberLauncherForActivityResult(ActivityResultContracts.PickVisualMedia()) { uri ->
        if (uri != null) decodeUri(context, uri)?.let { analyse(it.toShot(), uri.toString()) }
    }

    fun retake() { shot = null; result = null; error = null }

    Column(Modifier.fillMaxSize().background(Palette.bg).systemBarsPadding()) {
        if (isDismissal && !dismissed) {
            LockBar("Scan any object to turn off ${alarm?.label?.ifBlank { null } ?: "the alarm"}")
        } else {
            MissionHeader("OBJECT SCAN", "Food, gear, anything") {
                if (shot != null) Icon(Icons.Rounded.Refresh, "Retake", tint = Palette.text, modifier = Modifier.clickable(onClick = ::retake))
            }
        }
        if (!online) {
            OfflineNotice()
            // An alarm must always be stoppable: offer an offline mission instead.
            if (isDismissal && !dismissed) {
                Box(Modifier.padding(horizontal = Spacing.lg, vertical = Spacing.xs)) {
                    RevloButton("No internet? Solve math instead", onOfflineFallback, variant = ButtonVariant.Secondary)
                }
            }
        }

        Box(
            Modifier.weight(1f).fillMaxWidth().padding(horizontal = Spacing.lg)
                .clip(RoundedCornerShape(Radius.xl)).border(1.dp, Palette.border, RoundedCornerShape(Radius.xl))
                .background(Palette.surface),
        ) {
            val current = shot
            when {
                current != null -> Image(current.bitmap.asImageBitmap(), null, Modifier.fillMaxSize(), contentScale = ContentScale.Crop)
                hasCamera -> {
                    CameraPreview(front = false, imageCapture = imageCapture, modifier = Modifier.fillMaxSize())
                    Reticle()
                }
                else -> Column(
                    Modifier.fillMaxSize().padding(Spacing.xl),
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.spacedBy(Spacing.md, Alignment.CenterVertically),
                ) {
                    Icon(Icons.Outlined.PhotoCamera, null, tint = Palette.text, modifier = Modifier.size(30.dp))
                    Text("Camera access needed", style = Type.heading)
                    Text(
                        "Point the camera at food or gym equipment and the AI tells you what it is.",
                        style = Type.label.copy(fontWeight = FontWeight.Medium, color = Palette.textMuted),
                        textAlign = TextAlign.Center, modifier = Modifier.widthIn(max = 260.dp),
                    )
                    RevloButton("Allow camera", { cameraLauncher.launch(Manifest.permission.CAMERA) })
                }
            }
            if (loading) {
                Column(
                    Modifier.fillMaxSize().background(Color(0x8C000000)),
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.spacedBy(Spacing.md, Alignment.CenterVertically),
                ) {
                    CircularProgressIndicator(color = Color.White)
                    Text("Identifying…", style = Type.label.copy(color = Color.White))
                }
            }
        }

        val res = result
        if (res != null || error != null) {
            Column(
                Modifier.heightIn(max = 300.dp).verticalScroll(rememberScrollState()).padding(horizontal = Spacing.lg, vertical = Spacing.md),
            ) {
                if (res != null) {
                    RevloCard {
                        Eyebrow("Identified")
                        Text(res.title, style = Type.heading)
                        Text(res.detail, style = Type.body.copy(color = Palette.textMuted))
                        FactGrid(res.facts)
                    }
                } else error?.let { ErrorCard(it) }
            }
        }

        Box(Modifier.padding(Spacing.lg)) {
            when {
                isDismissal && dismissed -> RevloButton("Alarm off — done", { releaseLockScreen(context); onDone() }, icon = Icons.Rounded.Check)
                shot != null -> RevloButton("Scan something else", ::retake)
                else -> Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.SpaceBetween) {
                    Box(
                        Modifier.size(48.dp).clip(CircleShape).background(Palette.surface).border(1.dp, Palette.border, CircleShape)
                            .clickable { picker.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly)) },
                        contentAlignment = Alignment.Center,
                    ) { Icon(Icons.Outlined.Image, "Pick from library", tint = Palette.text, modifier = Modifier.size(20.dp)) }
                    // Shutter
                    Box(
                        Modifier.size(74.dp).alpha(if (hasCamera) 1f else 0.4f).clip(CircleShape)
                            .border(2.dp, Palette.borderStrong, CircleShape).padding(5.dp)
                            .clip(CircleShape).background(Palette.ink)
                            .clickable(enabled = hasCamera && !loading, onClick = ::capture),
                    )
                    Box(Modifier.size(48.dp))
                }
            }
        }
    }
}

/** Corner brackets framing the object. */
@Composable
private fun Reticle() {
    Canvas(Modifier.fillMaxSize().padding(32.dp)) {
        val len = 30.dp.toPx()
        val sw = 3.dp.toPx()
        val c = Color.White
        val w = size.width
        val h = size.height
        listOf(
            Offset(0f, 0f) to listOf(Offset(len, 0f), Offset(0f, len)),
            Offset(w, 0f) to listOf(Offset(w - len, 0f), Offset(w, len)),
            Offset(0f, h) to listOf(Offset(len, h), Offset(0f, h - len)),
            Offset(w, h) to listOf(Offset(w - len, h), Offset(w, h - len)),
        ).forEach { (corner, ends) -> ends.forEach { drawLine(c, corner, it, sw, StrokeCap.Round) } }
    }
}
