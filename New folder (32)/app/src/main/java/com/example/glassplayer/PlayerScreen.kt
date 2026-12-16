package com.example.glassplayer

import android.content.Context
import android.content.pm.ActivityInfo
import android.content.res.Configuration
import android.media.AudioManager
import android.net.Uri
import androidx.activity.ComponentActivity
import androidx.activity.compose.BackHandler
import androidx.annotation.OptIn
import androidx.compose.animation.*
import androidx.compose.animation.core.*
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.gestures.detectVerticalDragGestures
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.rounded.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.scale
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.WindowInsetsControllerCompat
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.media3.common.*
import androidx.media3.common.util.UnstableApi
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.ui.AspectRatioFrameLayout
import androidx.media3.ui.CaptionStyleCompat
import androidx.media3.ui.PlayerView
import kotlinx.coroutines.delay
import java.util.Locale
import kotlin.math.roundToInt

private data class Hud(
    val icon: ImageVector,
    val text: String,
    val align: Alignment,
    val id: Long = System.nanoTime()
)

private data class Opt(val label: String, val selected: Boolean, val onClick: () -> Unit)
private enum class MenuType(val title: String) { Speed("Playback speed"), Audio("Audio"), Subs("Subtitles"), SubStyle("Subtitle style") }

private fun fmt(ms: Long): String {
    val s = (ms / 1000).coerceAtLeast(0)
    val h = s / 3600
    val m = (s % 3600) / 60
    val sec = s % 60
    return if (h > 0) "%d:%02d:%02d".format(h, m, sec) else "%02d:%02d".format(m, sec)
}

private fun Format.nice(i: Int): String {
    label?.let { return it }
    val l = language
    return if (l != null && l != "und")
        Locale.forLanguageTag(l).displayLanguage.replaceFirstChar { it.uppercase() }
    else "Track ${i + 1}"
}

private fun ExoPlayer.pick(type: Int, group: Tracks.Group, i: Int) {
    trackSelectionParameters = trackSelectionParameters.buildUpon()
        .setTrackTypeDisabled(type, false)
        .setOverrideForType(TrackSelectionOverride(group.mediaTrackGroup, i))
        .build()
}

@OptIn(UnstableApi::class)
@Composable
fun PlayerScreen(uri: Uri, inPip: Boolean, onBack: () -> Unit, onEnterPip: () -> Unit) {
    val context = LocalContext.current
    val activity = context as ComponentActivity
    val window = activity.window
    val prefs = remember { context.getSharedPreferences("resume", Context.MODE_PRIVATE) }
    val am = remember { context.getSystemService(Context.AUDIO_SERVICE) as AudioManager }

    val player = remember {
        ExoPlayer.Builder(context)
            .setSeekBackIncrementMs(10_000)
            .setSeekForwardIncrementMs(10_000)
            .build()
    }

    // ---- state ----
    var isPlaying by remember { mutableStateOf(false) }
    var buffering by remember { mutableStateOf(true) }
    var ended by remember { mutableStateOf(false) }
    var position by remember { mutableLongStateOf(0L) }
    var duration by remember { mutableLongStateOf(0L) }
    var bufferedPos by remember { mutableLongStateOf(0L) }
    var speed by remember { mutableFloatStateOf(1f) }
    var tracks by remember { mutableStateOf(player.currentTracks) }
    var controlsVisible by remember { mutableStateOf(true) }
    var locked by remember { mutableStateOf(false) }
    var scrub by remember { mutableStateOf<Float?>(null) }
    var hud by remember { mutableStateOf<Hud?>(null) }
    var lastHud by remember { mutableStateOf<Hud?>(null) }
    var menu by remember { mutableStateOf<MenuType?>(null) }
    var lastMenu by remember { mutableStateOf<MenuType?>(null) }
    var resizeIndex by remember { mutableIntStateOf(0) }
    val resizeModes = listOf(
        AspectRatioFrameLayout.RESIZE_MODE_FIT,
        AspectRatioFrameLayout.RESIZE_MODE_ZOOM,
        AspectRatioFrameLayout.RESIZE_MODE_FILL
    )
    var dragMode by remember { mutableIntStateOf(0) }
    var brightness by remember {
        mutableFloatStateOf(window.attributes.screenBrightness.let { if (it < 0f) 0.5f else it })
    }
    var volume by remember {
        mutableFloatStateOf(am.getStreamVolume(AudioManager.STREAM_MUSIC).toFloat() / am.getStreamMaxVolume(AudioManager.STREAM_MUSIC))
    }
    val title = remember(uri) { Uri.decode(uri.lastPathSegment ?: "Video").substringAfterLast('/') }

    // subtitle look (saved between sessions)
    val settings = remember { context.getSharedPreferences("settings", Context.MODE_PRIVATE) }
    val subColors = remember { listOf(Color.White, Color(0xFFFFEB3B), Cyan, Color(0xFF69F0AE), Pink) }
    var subSize by remember { mutableFloatStateOf(settings.getFloat("sub_size", 0.0533f)) }
    var subBottom by remember { mutableFloatStateOf(settings.getFloat("sub_bottom", 0.08f)) }
    var subColorIdx by remember { mutableIntStateOf(settings.getInt("sub_color", 0)) }
    LaunchedEffect(subSize, subBottom, subColorIdx) {
        settings.edit().putFloat("sub_size", subSize).putFloat("sub_bottom", subBottom)
            .putInt("sub_color", subColorIdx).apply()
    }
    val isLandscape = LocalConfiguration.current.orientation == Configuration.ORIENTATION_LANDSCAPE
    val pipState by rememberUpdatedState(inPip)

    if (hud != null) lastHud = hud
    if (menu != null) lastMenu = menu

    // ---- helpers ----
    fun togglePlay() {
        when {
            player.playbackState == Player.STATE_ENDED -> { player.seekTo(0); player.play() }
            player.isPlaying -> player.pause()
            else -> player.play()
        }
    }

    fun seekBy(ms: Long) {
        val max = if (player.duration > 0) player.duration else Long.MAX_VALUE
        player.seekTo((player.currentPosition + ms).coerceIn(0L, max))
    }

    fun saveProgress() {
        if (player.currentMediaItem == null || player.playbackState == Player.STATE_ENDED) return
        val pos = player.currentPosition
        val e = prefs.edit().putLong(uri.toString(), pos)
        if (pos > 5000) e.putBoolean("done_$uri", false)
        e.apply()
    }
    val goBack = { saveProgress(); onBack() }

    // ---- player lifecycle ----
    LaunchedEffect(uri) {
        player.setMediaItem(MediaItem.fromUri(uri))
        player.prepare()
        val saved = prefs.getLong(uri.toString(), 0L)
        if (saved > 0) player.seekTo(saved)
        player.playWhenReady = true
    }

    DisposableEffect(player) {
        val l = object : Player.Listener {
            override fun onIsPlayingChanged(p: Boolean) { isPlaying = p }
            override fun onPlaybackStateChanged(state: Int) {
                buffering = state == Player.STATE_BUFFERING
                ended = state == Player.STATE_ENDED
                if (ended) { controlsVisible = true; prefs.edit().putLong(uri.toString(), 0L).putBoolean("done_$uri", true).apply() }
            }
            override fun onPlaybackParametersChanged(p: PlaybackParameters) { speed = p.speed }
            override fun onTracksChanged(t: Tracks) { tracks = t }
        }
        player.addListener(l)
        onDispose {
            if (player.currentMediaItem != null) {
                if (player.playbackState != Player.STATE_ENDED) {
                    val e = prefs.edit().putLong(uri.toString(), player.currentPosition)
                    if (player.currentPosition > 5000) e.putBoolean("done_$uri", false)
                    e.apply()
                }
            }
            player.removeListener(l)
            player.release()
        }
    }

    val lifecycle = LocalLifecycleOwner.current.lifecycle
    DisposableEffect(lifecycle) {
        val o = LifecycleEventObserver { _, e -> if (e == Lifecycle.Event.ON_STOP) player.pause() }
        lifecycle.addObserver(o)
        onDispose { lifecycle.removeObserver(o) }
    }

    // immersive mode + restore on exit
    DisposableEffect(Unit) {
        val c = WindowCompat.getInsetsController(window, window.decorView)
        c.systemBarsBehavior = WindowInsetsControllerCompat.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
        c.hide(WindowInsetsCompat.Type.systemBars())
        onDispose {
            c.show(WindowInsetsCompat.Type.systemBars())
            activity.requestedOrientation = ActivityInfo.SCREEN_ORIENTATION_UNSPECIFIED
        }
    }

    BackHandler { if (menu != null) menu = null else goBack() }

    // position ticker
    LaunchedEffect(player) {
        var n = 0
        while (true) {
            position = player.currentPosition
            duration = player.duration.coerceAtLeast(0L)
            bufferedPos = player.bufferedPosition
            if (++n % 25 == 0 && player.isPlaying) prefs.edit().putLong(uri.toString(), position).putBoolean("done_$uri", false).apply()
            delay(200)
        }
    }

    // auto-hide controls
    LaunchedEffect(controlsVisible, isPlaying, menu, scrub, hud) {
        if (controlsVisible && isPlaying && menu == null && scrub == null) {
            delay(3500)
            controlsVisible = false
        }
    }
    LaunchedEffect(hud) { if (hud != null) { delay(700); hud = null } }

    // ================= UI =================
    Box(Modifier.fillMaxSize().background(Color.Black)) {

        AndroidView(
            factory = { ctx ->
                PlayerView(ctx).also { v ->
                    v.useController = false
                    v.player = player
                    v.setShutterBackgroundColor(Color.Black.toArgb())
                }
            },
            update = {
                it.resizeMode = resizeModes[resizeIndex]
                it.keepScreenOn = isPlaying
                it.subtitleView?.apply {
                    setApplyEmbeddedStyles(false)
                    setApplyEmbeddedFontSizes(false)
                    setFractionalTextSize(subSize)
                    setBottomPaddingFraction(subBottom)
                    setStyle(
                        CaptionStyleCompat(
                            subColors[subColorIdx].toArgb(), Color.Transparent.toArgb(),
                            Color.Transparent.toArgb(), CaptionStyleCompat.EDGE_TYPE_OUTLINE,
                            Color.Black.toArgb(), null
                        )
                    )
                }
            },
            modifier = Modifier.fillMaxSize()
        )

        // ---- gesture layer ----
        if (!inPip) {
            Box(
                Modifier.fillMaxSize()
                    .pointerInput(locked) {
                        detectTapGestures(
                            onTap = { controlsVisible = !controlsVisible },
                            onDoubleTap = { o ->
                                if (locked) return@detectTapGestures
                                when {
                                    o.x < size.width * 0.35f -> {
                                        seekBy(-10_000)
                                        hud = Hud(Icons.Rounded.Replay10, "-10s", Alignment.CenterStart)
                                    }
                                    o.x > size.width * 0.65f -> {
                                        seekBy(10_000)
                                        hud = Hud(Icons.Rounded.Forward10, "+10s", Alignment.CenterEnd)
                                    }
                                    else -> togglePlay()
                                }
                            }
                        )
                    }
                    .pointerInput(locked) {
                        if (!locked) detectVerticalDragGestures(
                            onDragStart = { o -> dragMode = if (o.x < size.width / 2) 1 else 2 },
                            onVerticalDrag = { _, dy ->
                                val d = -dy / size.height * 1.3f
                                if (dragMode == 1) {
                                    brightness = (brightness + d).coerceIn(0.02f, 1f)
                                    window.attributes = window.attributes.apply { screenBrightness = brightness }
                                    hud = Hud(Icons.Rounded.BrightnessMedium, "${(brightness * 100).roundToInt()}%", Alignment.TopCenter)
                                } else {
                                    volume = (volume + d).coerceIn(0f, 1f)
                                    val max = am.getStreamMaxVolume(AudioManager.STREAM_MUSIC)
                                    am.setStreamVolume(AudioManager.STREAM_MUSIC, (volume * max).roundToInt(), 0)
                                    hud = Hud(
                                        if (volume == 0f) Icons.Rounded.VolumeOff else Icons.Rounded.VolumeUp,
                                        "${(volume * 100).roundToInt()}%", Alignment.TopCenter
                                    )
                                }
                            }
                        )
                    }
            )
        }

        // ---- HUD bubble ----
        AnimatedVisibility(
            visible = hud != null && !inPip,
            modifier = Modifier.align(lastHud?.align ?: Alignment.Center).padding(horizontal = 48.dp, vertical = 56.dp),
            enter = scaleIn(spring(Spring.DampingRatioMediumBouncy)) + fadeIn(),
            exit = scaleOut() + fadeOut()
        ) {
            lastHud?.let { h ->
                Glass(shape = RoundedCornerShape(50)) {
                    Row(
                        Modifier.padding(horizontal = 18.dp, vertical = 12.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        Icon(h.icon, null, tint = Color.White)
                        Text(h.text, color = Color.White, fontWeight = FontWeight.Bold)
                    }
                }
            }
        }

        // ---- buffering ----
        AnimatedVisibility(
            visible = buffering && !inPip,
            modifier = Modifier.align(Alignment.Center),
            enter = fadeIn() + scaleIn(), exit = fadeOut() + scaleOut()
        ) {
            Glass(Modifier.size(64.dp), CircleShape) {
                CircularProgressIndicator(
                    Modifier.align(Alignment.Center).size(30.dp),
                    color = Cyan, strokeWidth = 3.dp
                )
            }
        }

        val showControls = controlsVisible && !locked && !inPip

        // ---- top bar ----
        AnimatedVisibility(
            visible = showControls,
            modifier = Modifier.align(Alignment.TopCenter),
            enter = slideInVertically(spring(Spring.DampingRatioLowBouncy, Spring.StiffnessMediumLow)) { -it } + fadeIn(),
            exit = slideOutVertically(tween(250)) { -it } + fadeOut(tween(250))
        ) {
            Box(Modifier.fillMaxWidth().background(Brush.verticalGradient(listOf(Color.Black.copy(0.65f), Color.Transparent)))) {
                Row(
                    Modifier.displayCutoutPadding().padding(horizontal = 16.dp, vertical = 14.dp).statusBarsPadding(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    GlassButton(Icons.AutoMirrored.Rounded.ArrowBack, goBack)
                    Glass(Modifier.weight(1f).height(46.dp), RoundedCornerShape(50)) {
                        Text(
                            title, color = Color.White, fontWeight = FontWeight.SemiBold,
                            maxLines = 1, overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.align(Alignment.CenterStart).padding(horizontal = 18.dp)
                        )
                    }
                    GlassButton(Icons.Rounded.PictureInPictureAlt, onEnterPip)
                    GlassButton(Icons.Rounded.ScreenRotation, {
                        activity.requestedOrientation =
                            if (isLandscape) ActivityInfo.SCREEN_ORIENTATION_SENSOR_PORTRAIT
                            else ActivityInfo.SCREEN_ORIENTATION_SENSOR_LANDSCAPE
                    })
                    GlassButton(Icons.Rounded.Lock, { locked = true; controlsVisible = true })
                }
            }
        }

        // ---- center transport ----
        AnimatedVisibility(
            visible = showControls && !buffering,
            modifier = Modifier.align(Alignment.Center),
            enter = scaleIn(spring(Spring.DampingRatioMediumBouncy, Spring.StiffnessLow), initialScale = 0.6f) + fadeIn(),
            exit = scaleOut(targetScale = 0.8f) + fadeOut(tween(200))
        ) {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(28.dp)) {
                GlassButton(Icons.Rounded.Replay10, { seekBy(-10_000) }, size = 56.dp, iconSize = 30.dp)

                val centerIcon = when {
                    ended -> Icons.Rounded.Replay
                    isPlaying -> Icons.Rounded.Pause
                    else -> Icons.Rounded.PlayArrow
                }
                GlassButton(
                    centerIcon, { togglePlay() }, size = 84.dp, iconSize = 46.dp, tint = Color.White
                )

                GlassButton(Icons.Rounded.Forward10, { seekBy(10_000) }, size = 56.dp, iconSize = 30.dp)
            }
        }

        // ---- bottom panel ----
        AnimatedVisibility(
            visible = showControls,
            modifier = Modifier.align(Alignment.BottomCenter),
            enter = slideInVertically(spring(Spring.DampingRatioLowBouncy, Spring.StiffnessMediumLow)) { it } + fadeIn(),
            exit = slideOutVertically(tween(250)) { it } + fadeOut(tween(250))
        ) {
            Box(Modifier.fillMaxWidth().background(Brush.verticalGradient(listOf(Color.Transparent, Color.Black.copy(0.7f))))) {
                Glass(
                    Modifier.displayCutoutPadding().navigationBarsPadding()
                        .padding(horizontal = 16.dp, vertical = 16.dp).fillMaxWidth(),
                    RoundedCornerShape(30.dp)
                ) {
                    Column(Modifier.padding(horizontal = 20.dp, vertical = 12.dp)) {
                        val dur = duration.coerceAtLeast(1L)
                        val shownPos = scrub?.let { (it * dur).toLong() } ?: position
                        val progress = scrub ?: (position.toFloat() / dur)

                        GlassSeekBar(
                            bubbleText = fmt(shownPos),
                            progress = progress,
                            buffered = bufferedPos.toFloat() / dur,
                            onScrub = { scrub = it },
                            onScrubEnd = {
                                scrub?.let { player.seekTo((it * dur).toLong()) }
                                scrub = null
                            }
                        )
                        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                            Text(fmt(shownPos), color = Color.White, fontSize = 13.sp, fontWeight = FontWeight.Medium)
                            Text(fmt(duration), color = Color.White.copy(0.7f), fontSize = 13.sp)
                        }
                        Spacer(Modifier.height(10.dp))
                        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                            GlassChip({ menu = MenuType.Speed }, icon = Icons.Rounded.Speed,
                                label = if (speed == 1f) "1x" else "${speed}x")
                            GlassChip({ menu = MenuType.Subs }, icon = Icons.Rounded.ClosedCaption)
                            GlassChip({ menu = MenuType.Audio }, icon = Icons.Rounded.Audiotrack)
                            GlassChip({ resizeIndex = (resizeIndex + 1) % resizeModes.size }, icon = Icons.Rounded.AspectRatio)
                        }
                    }
                }
            }
        }

        // ---- unlock button ----
        AnimatedVisibility(
            visible = locked && controlsVisible && !inPip,
            modifier = Modifier.align(Alignment.CenterStart).displayCutoutPadding().padding(start = 24.dp),
            enter = scaleIn(spring(Spring.DampingRatioMediumBouncy)) + fadeIn(),
            exit = scaleOut() + fadeOut()
        ) {
            GlassButton(Icons.Rounded.LockOpen, { locked = false }, size = 56.dp, tint = Cyan)
        }

        // ---- menu overlay ----
        AnimatedVisibility(
            visible = menu != null && !inPip,
            enter = fadeIn(tween(200)) + scaleIn(spring(Spring.DampingRatioLowBouncy, Spring.StiffnessMediumLow), initialScale = 0.85f),
            exit = fadeOut(tween(150)) + scaleOut(targetScale = 0.9f)
        ) {
            Box(
                Modifier.fillMaxSize().background(Color.Black.copy(0.5f))
                    .clickable(interactionSource = remember { MutableInteractionSource() }, indication = null) { menu = null },
                contentAlignment = Alignment.Center
            ) {
                val type = lastMenu
                val opts: List<Opt> = when (type) {
                    MenuType.Speed -> listOf(0.5f, 0.75f, 1f, 1.25f, 1.5f, 2f).map { s ->
                        Opt(if (s == 1f) "Normal" else "${s}x", speed == s) { player.setPlaybackSpeed(s); menu = null }
                    }
                    MenuType.Audio -> tracks.groups
                        .filter { it.type == C.TRACK_TYPE_AUDIO && it.isSupported }
                        .flatMap { g ->
                            (0 until g.length).map { i ->
                                Opt(g.getTrackFormat(i).nice(i), g.isTrackSelected(i)) {
                                    player.pick(C.TRACK_TYPE_AUDIO, g, i); menu = null
                                }
                            }
                        }
                    MenuType.Subs -> {
                        val groups = tracks.groups.filter { it.type == C.TRACK_TYPE_TEXT && it.isSupported }
                        val anyOn = groups.any { it.isTrackSelected(0) || (0 until it.length).any { i -> it.isTrackSelected(i) } }
                        listOf(Opt("Off", !anyOn) {
                            player.trackSelectionParameters = player.trackSelectionParameters.buildUpon()
                                .setTrackTypeDisabled(C.TRACK_TYPE_TEXT, true).build()
                            menu = null
                        }) + groups.flatMap { g ->
                            (0 until g.length).map { i ->
                                Opt(g.getTrackFormat(i).nice(i), g.isTrackSelected(i)) {
                                    player.pick(C.TRACK_TYPE_TEXT, g, i); menu = null
                                }
                            }
                        } + Opt("Style: size, color, height", false) { menu = MenuType.SubStyle }
                    }
                    MenuType.SubStyle -> emptyList()
                    null -> emptyList()
                }

                Glass(
                    Modifier.widthIn(max = 360.dp).fillMaxWidth(0.85f)
                        .clickable(interactionSource = remember { MutableInteractionSource() }, indication = null) {},
                    RoundedCornerShape(28.dp)
                ) {
                    Column(Modifier.verticalScroll(rememberScrollState()).padding(20.dp)) {
                        Text(type?.title ?: "", color = Color.White, fontSize = 20.sp, fontWeight = FontWeight.Bold)
                        Spacer(Modifier.height(12.dp))
                        if (type == MenuType.SubStyle) {
                            Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                                Glass(Modifier.fillMaxWidth().height(72.dp), RoundedCornerShape(18.dp)) {
                                    Text(
                                        "Sample subtitle", color = subColors[subColorIdx],
                                        fontSize = (subSize * 420).sp, fontWeight = FontWeight.SemiBold,
                                        modifier = Modifier.align(Alignment.Center)
                                    )
                                }
                                Spacer(Modifier.height(6.dp))
                                Text("Size", color = Color.White.copy(0.7f), fontSize = 13.sp)
                                Slider(
                                    value = subSize, onValueChange = { subSize = it }, valueRange = 0.03f..0.12f,
                                    colors = SliderDefaults.colors(
                                        thumbColor = Color.White, activeTrackColor = Cyan,
                                        inactiveTrackColor = Color.White.copy(0.2f)
                                    )
                                )
                                Text("Height from bottom", color = Color.White.copy(0.7f), fontSize = 13.sp)
                                Slider(
                                    value = subBottom, onValueChange = { subBottom = it }, valueRange = 0f..0.4f,
                                    colors = SliderDefaults.colors(
                                        thumbColor = Color.White, activeTrackColor = Violet,
                                        inactiveTrackColor = Color.White.copy(0.2f)
                                    )
                                )
                                Text("Color", color = Color.White.copy(0.7f), fontSize = 13.sp)
                                Row(
                                    Modifier.padding(vertical = 8.dp),
                                    horizontalArrangement = Arrangement.spacedBy(14.dp)
                                ) {
                                    subColors.forEachIndexed { i, c ->
                                        val sel = i == subColorIdx
                                        val sc by animateFloatAsState(
                                            if (sel) 1.2f else 1f, spring(Spring.DampingRatioMediumBouncy), label = "sw"
                                        )
                                        Box(
                                            Modifier.size(34.dp).scale(sc).clip(CircleShape).background(c)
                                                .border(if (sel) 3.dp else 1.dp, if (sel) Color.White else Color.White.copy(0.4f), CircleShape)
                                                .clickable(interactionSource = remember { MutableInteractionSource() }, indication = null) { subColorIdx = i }
                                        )
                                    }
                                }
                                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                                    GlassChip({ subSize = 0.0533f; subBottom = 0.08f; subColorIdx = 0 }, label = "Reset")
                                    GlassChip({ menu = null }, icon = Icons.Rounded.Check, label = "Done")
                                }
                            }
                        } else Column(Modifier.heightIn(max = 280.dp).verticalScroll(rememberScrollState())) {
                            if (opts.isEmpty()) {
                                Text("Nothing else available", color = Color.White.copy(0.6f), modifier = Modifier.padding(vertical = 12.dp))
                            }
                            opts.forEach { o ->
                                val bg by animateColorAsState(
                                    if (o.selected) Violet.copy(0.35f) else Color.Transparent, label = "opt"
                                )
                                Row(
                                    Modifier.fillMaxWidth().padding(vertical = 3.dp)
                                        .background(bg, RoundedCornerShape(16.dp))
                                        .clickable(interactionSource = remember { MutableInteractionSource() }, indication = null, onClick = o.onClick)
                                        .padding(horizontal = 14.dp, vertical = 12.dp),
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    Text(o.label, color = Color.White, modifier = Modifier.weight(1f),
                                        fontWeight = if (o.selected) FontWeight.Bold else FontWeight.Normal)
                                    if (o.selected) Icon(Icons.Rounded.Check, null, tint = Cyan)
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}

