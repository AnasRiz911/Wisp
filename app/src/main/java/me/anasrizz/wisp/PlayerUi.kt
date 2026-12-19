@file:OptIn(androidx.compose.material3.ExperimentalMaterial3ExpressiveApi::class, androidx.compose.material3.ExperimentalMaterial3Api::class)

package me.anasrizz.wisp

import android.app.Activity
import android.content.pm.ActivityInfo
import android.media.AudioManager
import androidx.compose.animation.*
import androidx.compose.animation.core.*
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.media3.ui.AspectRatioFrameLayout
import androidx.media3.ui.PlayerView
import kotlinx.coroutines.delay
import kotlin.math.PI
import kotlin.math.sin

@Composable
fun WispTheme(content: @Composable () -> Unit) {
    val scheme = darkColorScheme(
        primary = Color(Ui.ACCENT), onPrimary = Color(Ui.ON_ACCENT), background = Color(Ui.BG), surface = Color(Ui.CARD),
        surfaceVariant = Color(Ui.TONAL), secondaryContainer = Color(Ui.TONAL), onSecondaryContainer = Color.White,
        onSurface = Color.White, onBackground = Color.White,
    )
    MaterialExpressiveTheme(colorScheme = scheme, motionScheme = MotionScheme.expressive(), content = content)
}

/** The squiggly progress line: the played part waves, the rest is a flat track. Drag or tap to seek. */
@Composable
fun WavySeek(value: Float, buffered: Float, waving: Boolean, onSeek: (Float) -> Unit, modifier: Modifier = Modifier) {
    val primary = MaterialTheme.colorScheme.primary
    val track = MaterialTheme.colorScheme.surfaceVariant
    val amp by animateFloatAsState(if (waving) 1f else 0f, spring(dampingRatio = 0.5f, stiffness = 200f), label = "amp")
    val phase by rememberInfiniteTransition(label = "wave").animateFloat(0f, (2 * PI).toFloat(),
        infiniteRepeatable(tween(1400, easing = LinearEasing)), label = "phase")
    var drag by remember { mutableStateOf<Float?>(null) }
    val shown = drag ?: value
    Canvas(modifier.height(40.dp).pointerInput(Unit) {
        detectTapGestures { onSeek((it.x / size.width).coerceIn(0f, 1f)) }
    }.pointerInput(Unit) {
        detectHorizontalDragGestures(
            onDragStart = { drag = (it.x / size.width).coerceIn(0f, 1f) },
            onDragEnd = { drag?.let(onSeek); drag = null }, onDragCancel = { drag = null },
        ) { c, _ -> drag = (c.position.x / size.width).coerceIn(0f, 1f) }
    }) {
        val w = size.width; val cy = size.height / 2; val x = w * shown
        val stroke = 5.dp.toPx(); val a = 5.dp.toPx() * amp; val len = 26.dp.toPx()
        drawLine(track, Offset(x, cy), Offset(w, cy), stroke, StrokeCap.Round)
        drawLine(primary.copy(alpha = 0.35f), Offset(x, cy), Offset(w * buffered.coerceAtLeast(shown), cy), stroke, StrokeCap.Round)
        val path = Path()
        var px = 0f
        path.moveTo(0f, cy)
        while (px < x) { px += 3f; path.lineTo(px.coerceAtMost(x), cy + a * sin((px / len) * 2 * PI.toFloat() - phase)) }
        drawPath(path, primary, style = Stroke(stroke, cap = StrokeCap.Round))
        drawCircle(primary, 9.dp.toPx(), Offset(x, cy))
    }
}

private fun time(ms: Long): String {
    val s = (ms / 1000).coerceAtLeast(0); val h = s / 3600; val m = s % 3600 / 60; val sec = s % 60
    return if (h > 0) "%d:%02d:%02d".format(h, m, sec) else "%d:%02d".format(m, sec)
}

@Composable
fun PlayerHost(p: WispPlayer) {
    WispTheme {
        AnimatedVisibility(p.open, enter = fadeIn() + scaleIn(initialScale = 0.9f, animationSpec = spring(0.6f, 300f)), exit = fadeOut() + scaleOut(targetScale = 0.9f)) {
            if (p.mirror) Dock(p) else Full(p)
        }
    }
}

@Composable
private fun Speeds(p: WispPlayer) {
    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
        listOf(0.5f, 0.75f, 1f, 1.25f, 1.5f, 2f).forEach { r ->
            FilterChip(p.rate == r, { p.speed(r) }, label = { Text(if (r == 1f) "1x" else "${r}x") })
        }
    }
}

/** Page-owned media (built in memory): the page keeps the picture, Wisp shows the controls. */
@Composable
private fun Dock(p: WispPlayer) {
    var more by remember { mutableStateOf(false) }
    Box(Modifier.fillMaxSize().padding(bottom = 84.dp), contentAlignment = Alignment.BottomCenter) {
        Surface(Modifier.padding(12.dp).fillMaxWidth(), shape = RoundedCornerShape(32.dp), color = MaterialTheme.colorScheme.surface, tonalElevation = 6.dp) {
            Column(Modifier.padding(16.dp)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    FilledIconButton({ p.toggle() }, Modifier.size(52.dp)) {
                        Icon(if (p.playing) Icons.Default.Pause else Icons.Default.PlayArrow, "Play or pause")
                    }
                    Column(Modifier.weight(1f).padding(horizontal = 12.dp)) {
                        Text(p.title.ifBlank { "Playing" }, maxLines = 1, overflow = TextOverflow.Ellipsis, style = MaterialTheme.typography.titleMedium)
                        Text("${time(p.pos)} / ${time(p.dur)}", style = MaterialTheme.typography.labelMedium)
                    }
                    IconButton({ p.pageFullscreen() }) { Icon(Icons.Default.Fullscreen, "Full screen") }
                    IconButton({ more = !more }) { Icon(Icons.Default.Tune, "More") }
                    IconButton({ p.close() }) { Icon(Icons.Default.Close, "Stop") }
                }
                WavySeek(if (p.dur > 0) p.pos / p.dur.toFloat() else 0f, 0f, p.playing, { p.seekTo((it * p.dur).toLong()) }, Modifier.fillMaxWidth())
                AnimatedVisibility(more) {
                    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        Speeds(p)
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            FilterChip(p.muted, { p.mute(!p.muted) }, label = { Text("Mute") })
                            FilterChip(p.loop, { p.loopTo(!p.loop) }, label = { Text("Loop") })
                            AssistChip({ p.seekBy(-10_000) }, label = { Text("-10 s") })
                            AssistChip({ p.seekBy(10_000) }, label = { Text("+10 s") })
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun Full(p: WispPlayer) {
    val act = LocalContext.current as Activity
    val audioMgr = remember { act.getSystemService(AudioManager::class.java) }
    var controls by remember { mutableStateOf(true) }
    var locked by remember { mutableStateOf(false) }
    var sheet by remember { mutableStateOf(false) }
    var hud by remember { mutableStateOf<String?>(null) }
    var landscape by remember { mutableStateOf(false) }
    var boost by remember { mutableStateOf(false) }
    var normal by remember { mutableFloatStateOf(1f) }
    LaunchedEffect(controls, p.playing, sheet, locked) { if (controls && p.playing && !sheet) { delay(3500); controls = false } }
    LaunchedEffect(hud) { if (hud != null) { delay(900); hud = null } }
    DisposableEffect(Unit) { onDispose { act.requestedOrientation = ActivityInfo.SCREEN_ORIENTATION_UNSPECIFIED } }

    Box(Modifier.fillMaxSize().background(Color.Black)
        .pointerInput(locked) {
            detectTapGestures(
                onTap = { controls = !controls },
                onDoubleTap = { if (!locked) { val left = it.x < size.width / 2; p.seekBy(if (left) -10_000 else 10_000); hud = if (left) "-10 s" else "+10 s" } },
                onLongPress = { if (!locked) { normal = p.rate; p.speed(2f); boost = true } },
                onPress = { tryAwaitRelease(); if (boost) { boost = false; p.speed(normal) } },
            )
        }
        .pointerInput(locked) {
            // Vertical swipe: left half brightness, right half volume.
            if (!locked) detectVerticalDragGestures { change, dy ->
                val left = change.position.x < size.width / 2
                if (left) {
                    val lp = act.window.attributes
                    val cur = if (lp.screenBrightness < 0) 0.5f else lp.screenBrightness
                    lp.screenBrightness = (cur - dy / size.height).coerceIn(0.02f, 1f); act.window.attributes = lp
                    hud = "Brightness ${(lp.screenBrightness * 100).toInt()}%"
                } else {
                    val max = audioMgr.getStreamMaxVolume(AudioManager.STREAM_MUSIC)
                    val cur = audioMgr.getStreamVolume(AudioManager.STREAM_MUSIC)
                    val next = (cur - (dy / size.height * max * 1.6f)).coerceIn(0f, max.toFloat())
                    if (next.toInt() != cur) audioMgr.setStreamVolume(AudioManager.STREAM_MUSIC, next.toInt(), 0)
                    hud = "Volume ${(audioMgr.getStreamVolume(AudioManager.STREAM_MUSIC) * 100 / max)}%"
                }
            }
        }) {
        if (p.audio) {
            Column(Modifier.align(Alignment.Center), horizontalAlignment = Alignment.CenterHorizontally) {
                Box(Modifier.size(160.dp).clip(RoundedCornerShape(48.dp)).background(MaterialTheme.colorScheme.surfaceVariant), contentAlignment = Alignment.Center) {
                    Icon(Icons.Default.MusicNote, null, Modifier.size(80.dp), tint = MaterialTheme.colorScheme.primary)
                }
            }
        }
        AndroidView({ c ->
            PlayerView(c).apply { useController = false; setShutterBackgroundColor(android.graphics.Color.BLACK) }
        }, Modifier.fillMaxSize(), update = {
            it.player = p.player
            it.resizeMode = when (p.fit) { 1 -> AspectRatioFrameLayout.RESIZE_MODE_ZOOM; 2 -> AspectRatioFrameLayout.RESIZE_MODE_FILL; else -> AspectRatioFrameLayout.RESIZE_MODE_FIT }
        })
        if (p.buffering || (p.player == null && p.error == null)) LoadingIndicator(Modifier.align(Alignment.Center).size(64.dp))
        p.error?.let { Text(it, Modifier.align(Alignment.Center).padding(32.dp), color = Color.White) }
        hud?.let { Surface(Modifier.align(Alignment.TopCenter).padding(top = 80.dp), shape = CircleShape, color = Color(0xCC000000)) { Text(it, Modifier.padding(horizontal = 20.dp, vertical = 10.dp), color = Color.White) } }
        if (boost) Surface(Modifier.align(Alignment.TopCenter).padding(top = 24.dp), shape = CircleShape, color = MaterialTheme.colorScheme.primary) { Text("2x", Modifier.padding(horizontal = 16.dp, vertical = 6.dp), color = MaterialTheme.colorScheme.onPrimary) }

        AnimatedVisibility(controls, Modifier.fillMaxSize(), enter = fadeIn(), exit = fadeOut()) {
            Box(Modifier.fillMaxSize().background(Color(0x66000000))) {
                if (locked) {
                    FilledTonalIconButton({ locked = false }, Modifier.align(Alignment.CenterStart).padding(16.dp)) { Icon(Icons.Default.Lock, "Unlock") }
                } else {
                    Row(Modifier.align(Alignment.TopCenter).fillMaxWidth().statusBarsPadding().padding(8.dp), verticalAlignment = Alignment.CenterVertically) {
                        IconButton({ p.close() }) { Icon(Icons.Default.Close, "Close player", tint = Color.White) }
                        Text(p.title, Modifier.weight(1f), color = Color.White, maxLines = 1, overflow = TextOverflow.Ellipsis, style = MaterialTheme.typography.titleMedium)
                        IconButton({ locked = true }) { Icon(Icons.Default.LockOpen, "Lock controls", tint = Color.White) }
                        IconButton({ sheet = true }) { Icon(Icons.Default.Tune, "More", tint = Color.White) }
                    }
                    Row(Modifier.align(Alignment.Center), horizontalArrangement = Arrangement.spacedBy(28.dp), verticalAlignment = Alignment.CenterVertically) {
                        IconButton({ p.seekBy(-10_000) }, Modifier.size(56.dp)) { Icon(Icons.Default.Replay10, "Back 10 seconds", Modifier.size(36.dp), tint = Color.White) }
                        FilledIconButton({ p.toggle() }, Modifier.size(80.dp)) { Icon(if (p.playing) Icons.Default.Pause else Icons.Default.PlayArrow, "Play or pause", Modifier.size(44.dp)) }
                        IconButton({ p.seekBy(10_000) }, Modifier.size(56.dp)) { Icon(Icons.Default.Forward10, "Forward 10 seconds", Modifier.size(36.dp), tint = Color.White) }
                    }
                    Column(Modifier.align(Alignment.BottomCenter).fillMaxWidth().navigationBarsPadding().padding(horizontal = 20.dp, vertical = 12.dp)) {
                        WavySeek(if (p.dur > 0) p.pos / p.dur.toFloat() else 0f, if (p.dur > 0) p.buffered / p.dur.toFloat() else 0f, p.playing,
                            { p.seekTo((it * p.dur).toLong()) }, Modifier.fillMaxWidth())
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Text("${time(p.pos)} / ${time(p.dur)}", color = Color.White, style = MaterialTheme.typography.labelLarge)
                            Spacer(Modifier.weight(1f))
                            AssistChip({ sheet = true }, label = { Text(if (p.rate == 1f) "1x" else "${p.rate}x") })
                            IconButton({ landscape = !landscape; act.requestedOrientation = if (landscape) ActivityInfo.SCREEN_ORIENTATION_SENSOR_LANDSCAPE else ActivityInfo.SCREEN_ORIENTATION_UNSPECIFIED }) {
                                Icon(Icons.Default.ScreenRotation, "Rotate", tint = Color.White)
                            }
                        }
                    }
                }
            }
        }
    }

    if (sheet) ModalBottomSheet({ sheet = false }, containerColor = MaterialTheme.colorScheme.surface) {
        Column(Modifier.padding(horizontal = 20.dp).padding(bottom = 32.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            Text("Speed", style = MaterialTheme.typography.titleMedium); Speeds(p)
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                FilterChip(p.muted, { p.mute(!p.muted) }, label = { Text("Mute") })
                FilterChip(p.loop, { p.loopTo(!p.loop) }, label = { Text("Loop") })
                FilterChip(p.captions, { p.showCaptions(!p.captions) }, label = { Text("Captions") })
            }
            if (!p.audio) {
                Text("Picture", style = MaterialTheme.typography.titleMedium)
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    listOf("Fit", "Zoom", "Fill").forEachIndexed { i, n -> FilterChip(p.fit == i, { p.fit = i }, label = { Text(n) }) }
                }
                Text("Quality limit", style = MaterialTheme.typography.titleMedium)
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    listOf(0 to "Auto", 360 to "360p", 720 to "720p", 1080 to "1080p").forEach { (h, n) -> FilterChip(p.maxHeight == h, { p.setQuality(h) }, label = { Text(n) }) }
                }
            }
            Text("Tip: double-tap sides to skip, hold for 2x, swipe the left side for brightness and the right for volume.", style = MaterialTheme.typography.bodySmall)
        }
    }
}
