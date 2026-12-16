package com.example.glassplayer

import android.Manifest
import android.content.ContentUris
import android.content.Context
import android.content.SharedPreferences
import android.content.pm.PackageManager
import android.graphics.Bitmap
import android.net.Uri
import android.os.Build
import android.provider.MediaStore
import android.util.LruCache
import android.util.Size
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.*
import androidx.compose.animation.core.*
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.FolderOpen
import androidx.compose.material.icons.rounded.Link
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.VideoLibrary
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.scale
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.content.ContextCompat
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext

data class DeviceVideo(
    val id: Long,
    val uri: Uri,
    val name: String,
    val durationMs: Long,
    val size: Long
)

private object Thumbs {
    val cache = LruCache<Long, Bitmap>(120)
}

private val videoPermission: String
    get() = if (Build.VERSION.SDK_INT >= 33) Manifest.permission.READ_MEDIA_VIDEO
    else Manifest.permission.READ_EXTERNAL_STORAGE

private fun hasVideoPermission(ctx: Context) =
    ContextCompat.checkSelfPermission(ctx, videoPermission) == PackageManager.PERMISSION_GRANTED

private fun loadVideos(ctx: Context): List<DeviceVideo> {
    val out = mutableListOf<DeviceVideo>()
    val collection = MediaStore.Video.Media.EXTERNAL_CONTENT_URI
    val proj = arrayOf(
        MediaStore.Video.Media._ID,
        MediaStore.Video.Media.DISPLAY_NAME,
        MediaStore.Video.Media.DURATION,
        MediaStore.Video.Media.SIZE
    )
    ctx.contentResolver.query(collection, proj, null, null, "${MediaStore.Video.Media.DATE_ADDED} DESC")?.use { c ->
        val idC = c.getColumnIndexOrThrow(MediaStore.Video.Media._ID)
        val nameC = c.getColumnIndexOrThrow(MediaStore.Video.Media.DISPLAY_NAME)
        val durC = c.getColumnIndexOrThrow(MediaStore.Video.Media.DURATION)
        val sizeC = c.getColumnIndexOrThrow(MediaStore.Video.Media.SIZE)
        while (c.moveToNext()) {
            val id = c.getLong(idC)
            out += DeviceVideo(
                id, ContentUris.withAppendedId(collection, id),
                c.getString(nameC) ?: "Video", c.getLong(durC), c.getLong(sizeC)
            )
        }
    }
    return out
}

private fun fmtTime(ms: Long): String {
    val s = (ms / 1000).coerceAtLeast(0)
    val h = s / 3600
    val m = (s % 3600) / 60
    val sec = s % 60
    return if (h > 0) "%d:%02d:%02d".format(h, m, sec) else "%02d:%02d".format(m, sec)
}

private fun fmtSize(bytes: Long): String {
    val mb = bytes / 1048576f
    return if (mb >= 1024) "%.1f GB".format(mb / 1024f) else "%.0f MB".format(mb)
}

@Composable
fun HomeScreen(onPlay: (Uri) -> Unit, onPick: () -> Unit) {
    val ctx = LocalContext.current
    val prefs = remember { ctx.getSharedPreferences("resume", Context.MODE_PRIVATE) }

    var granted by remember { mutableStateOf(hasVideoPermission(ctx)) }
    val permLauncher = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { granted = it }
    var videos by remember { mutableStateOf<List<DeviceVideo>?>(null) }
    var showLink by remember { mutableStateOf(false) }
    var url by remember { mutableStateOf("") }

    LaunchedEffect(granted) {
        if (granted) {
            videos = withContext(Dispatchers.IO) { runCatching { loadVideos(ctx) }.getOrDefault(emptyList()) }
        }
    }

    AuroraBackground(Modifier.fillMaxSize()) {
        LazyColumn(
            Modifier.fillMaxSize().systemBarsPadding(),
            contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 12.dp, bottom = 32.dp)
        ) {
            item {
                Column(Modifier.padding(bottom = 12.dp)) {
                    Text("Glass Player", color = Color.White, fontSize = 30.sp, fontWeight = FontWeight.Bold)
                    val count = videos?.size
                    Text(
                        if (count != null) "$count videos on this phone" else "Your videos",
                        color = Color.White.copy(0.7f)
                    )
                    Spacer(Modifier.height(14.dp))
                    Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                        GlassChip({ showLink = !showLink }, icon = Icons.Rounded.Link, label = "Open link")
                        GlassChip(onPick, icon = Icons.Rounded.FolderOpen, label = "Browse files")
                    }
                }
            }

            item {
                AnimatedVisibility(
                    showLink,
                    enter = expandVertically(spring(Spring.DampingRatioLowBouncy)) + fadeIn(),
                    exit = shrinkVertically() + fadeOut()
                ) {
                    Glass(Modifier.padding(bottom = 12.dp).fillMaxWidth(), RoundedCornerShape(24.dp)) {
                        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                            OutlinedTextField(
                                value = url,
                                onValueChange = { url = it },
                                singleLine = true,
                                placeholder = { Text("https://…/video.m3u8", color = Color.White.copy(0.4f), maxLines = 1, overflow = TextOverflow.Ellipsis) },
                                shape = RoundedCornerShape(18.dp),
                                modifier = Modifier.fillMaxWidth(),
                                colors = OutlinedTextFieldDefaults.colors(
                                    focusedTextColor = Color.White, unfocusedTextColor = Color.White,
                                    focusedBorderColor = Cyan, unfocusedBorderColor = Color.White.copy(0.3f),
                                    cursorColor = Cyan
                                )
                            )
                            GradientButton("Play link", Icons.Rounded.PlayArrow, {
                                if (url.isNotBlank()) onPlay(Uri.parse(url.trim()))
                            }, Modifier.fillMaxWidth())
                        }
                    }
                }
            }

            if (!granted) {
                item {
                    Glass(Modifier.fillMaxWidth(), RoundedCornerShape(24.dp)) {
                        Column(
                            Modifier.padding(20.dp),
                            verticalArrangement = Arrangement.spacedBy(14.dp),
                            horizontalAlignment = Alignment.CenterHorizontally
                        ) {
                            Icon(Icons.Rounded.VideoLibrary, null, tint = Cyan, modifier = Modifier.size(40.dp))
                            Text(
                                "Allow access to show all the videos on your phone.",
                                color = Color.White, fontWeight = FontWeight.Medium
                            )
                            GradientButton("Allow access", Icons.Rounded.PlayArrow, {
                                permLauncher.launch(videoPermission)
                            }, Modifier.fillMaxWidth())
                        }
                    }
                }
            } else {
                val list = videos
                if (list == null) {
                    item {
                        Box(Modifier.fillMaxWidth().padding(40.dp), contentAlignment = Alignment.Center) {
                            CircularProgressIndicator(color = Cyan)
                        }
                    }
                } else if (list.isEmpty()) {
                    item {
                        Text(
                            "No videos found on this phone.",
                            color = Color.White.copy(0.7f),
                            modifier = Modifier.padding(24.dp)
                        )
                    }
                } else {
                    items(list, key = { it.id }) { v ->
                        VideoRow(v, list.indexOf(v), prefs) { onPlay(v.uri) }
                    }
                }
            }
        }
    }
}

@Composable
private fun VideoRow(v: DeviceVideo, index: Int, prefs: SharedPreferences, onClick: () -> Unit) {
    var visible by remember { mutableStateOf(false) }
    LaunchedEffect(Unit) {
        delay(index.coerceAtMost(8) * 45L)
        visible = true
    }

    val done = prefs.getBoolean("done_${v.uri}", false)
    val frac = when {
        done -> 1f
        v.durationMs > 0 -> (prefs.getLong(v.uri.toString(), 0L).toFloat() / v.durationMs).coerceIn(0f, 1f)
        else -> 0f
    }
    var target by remember { mutableFloatStateOf(0f) }
    LaunchedEffect(frac) {
        delay(350)
        target = frac
    }
    val animFrac by animateFloatAsState(target, tween(900, easing = FastOutSlowInEasing), label = "watched")

    val src = remember { MutableInteractionSource() }
    val pressed by src.collectIsPressedAsState()
    val pressScale by animateFloatAsState(
        if (pressed) 0.97f else 1f,
        spring(Spring.DampingRatioMediumBouncy), label = "press"
    )

    AnimatedVisibility(
        visible,
        enter = fadeIn(tween(400)) + slideInVertically(tween(450, easing = FastOutSlowInEasing)) { it / 5 }
    ) {
        Glass(
            Modifier.padding(vertical = 6.dp).fillMaxWidth().scale(pressScale)
                .clickable(interactionSource = src, indication = null, onClick = onClick),
            RoundedCornerShape(22.dp)
        ) {
            Column {
                Row(Modifier.padding(10.dp), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                    Box(Modifier.width(132.dp).aspectRatio(16 / 9f).clip(RoundedCornerShape(14.dp))) {
                        VideoThumb(v, Modifier.fillMaxSize())
                        Text(
                            fmtTime(v.durationMs), color = Color.White, fontSize = 11.sp, fontWeight = FontWeight.SemiBold,
                            modifier = Modifier.align(Alignment.BottomEnd).padding(6.dp)
                                .background(Color.Black.copy(0.6f), RoundedCornerShape(8.dp))
                                .padding(horizontal = 6.dp, vertical = 2.dp)
                        )
                    }
                    Column(Modifier.weight(1f).align(Alignment.CenterVertically), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                        Text(
                            v.name, color = Color.White, fontWeight = FontWeight.SemiBold,
                            maxLines = 2, overflow = TextOverflow.Ellipsis
                        )
                        Text(fmtSize(v.size), color = Color.White.copy(0.6f), fontSize = 12.sp)
                    }
                }

                // watch progress
                Row(
                    Modifier.padding(start = 14.dp, end = 14.dp, bottom = 12.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Box(
                        Modifier.weight(1f).height(6.dp).clip(RoundedCornerShape(50))
                            .background(Color.White.copy(0.15f))
                    ) {
                        Box(
                            Modifier.fillMaxHeight().fillMaxWidth(animFrac).clip(RoundedCornerShape(50))
                                .background(Brush.horizontalGradient(listOf(Cyan, Violet, Pink)))
                        )
                    }
                    Spacer(Modifier.width(10.dp))
                    Text(
                        when {
                            done -> "Watched"
                            frac <= 0f -> "New"
                            else -> "${(frac * 100).toInt()}%"
                        },
                        color = if (done) Cyan else Color.White.copy(0.75f),
                        fontSize = 12.sp, fontWeight = FontWeight.SemiBold
                    )
                }
            }
        }
    }
}

@Suppress("DEPRECATION")
@Composable
private fun VideoThumb(v: DeviceVideo, modifier: Modifier) {
    val ctx = LocalContext.current
    val bmp by produceState<Bitmap?>(Thumbs.cache.get(v.id), v.id) {
        if (value == null) {
            value = withContext(Dispatchers.IO) {
                runCatching {
                    if (Build.VERSION.SDK_INT >= 29)
                        ctx.contentResolver.loadThumbnail(v.uri, Size(480, 270), null)
                    else
                        MediaStore.Video.Thumbnails.getThumbnail(
                            ctx.contentResolver, v.id, MediaStore.Video.Thumbnails.MINI_KIND, null
                        )
                }.getOrNull()?.also { Thumbs.cache.put(v.id, it) }
            }
        }
    }
    Box(modifier.background(Brush.linearGradient(listOf(Violet.copy(0.5f), Cyan.copy(0.3f))))) {
        Crossfade(bmp, animationSpec = tween(350), label = "thumb") { b ->
            if (b != null) {
                Image(b.asImageBitmap(), null, Modifier.fillMaxSize(), contentScale = ContentScale.Crop)
            }
        }
    }
}
