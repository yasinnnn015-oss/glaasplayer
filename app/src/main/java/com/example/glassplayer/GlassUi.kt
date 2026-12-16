package com.example.glassplayer

import android.net.Uri
import androidx.compose.animation.*
import androidx.compose.animation.core.*
import androidx.compose.foundation.*
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.FolderOpen
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.draw.scale
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.*
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

// ---------- Palette ----------
val Bg = Color(0xFF0B0B1A)
val Cyan = Color(0xFF5CE1E6)
val Violet = Color(0xFF8B5CF6)
val Pink = Color(0xFFFF6FB5)

@Composable
fun GlassTheme(content: @Composable () -> Unit) {
    MaterialTheme(
        colorScheme = darkColorScheme(primary = Cyan, secondary = Violet, background = Bg, surface = Bg),
        content = content
    )
}

// ---------- Glass surface ----------
@Composable
fun Glass(
    modifier: Modifier = Modifier,
    shape: Shape = RoundedCornerShape(24.dp),
    tint: Color = Color.White,
    content: @Composable BoxScope.() -> Unit
) {
    Box(
        modifier
            .clip(shape)
            .background(Color.Black.copy(alpha = 0.28f))
            .background(Brush.linearGradient(listOf(tint.copy(alpha = 0.22f), tint.copy(alpha = 0.06f))))
            .border(
                1.dp,
                Brush.linearGradient(listOf(Color.White.copy(0.55f), Color.White.copy(0.06f), Color.White.copy(0.22f))),
                shape
            ),
        content = content
    )
}

@Composable
fun GlassButton(
    icon: ImageVector,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    size: Dp = 46.dp,
    iconSize: Dp = 24.dp,
    tint: Color = Color.White
) {
    val src = remember { MutableInteractionSource() }
    val pressed by src.collectIsPressedAsState()
    val scale by animateFloatAsState(
        if (pressed) 0.86f else 1f,
        spring(Spring.DampingRatioMediumBouncy, Spring.StiffnessMedium), label = "btn"
    )
    Glass(
        modifier.size(size).scale(scale)
            .clickable(interactionSource = src, indication = null, onClick = onClick),
        CircleShape
    ) {
        Icon(icon, null, tint = tint, modifier = Modifier.align(Alignment.Center).size(iconSize))
    }
}

@Composable
fun GlassChip(
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    icon: ImageVector? = null,
    label: String? = null
) {
    val src = remember { MutableInteractionSource() }
    val pressed by src.collectIsPressedAsState()
    val scale by animateFloatAsState(
        if (pressed) 0.9f else 1f,
        spring(Spring.DampingRatioMediumBouncy), label = "chip"
    )
    Glass(
        modifier.height(40.dp).scale(scale)
            .clickable(interactionSource = src, indication = null, onClick = onClick),
        RoundedCornerShape(50)
    ) {
        Row(
            Modifier.align(Alignment.Center).padding(horizontal = 14.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(6.dp)
        ) {
            if (icon != null) Icon(icon, null, tint = Color.White, modifier = Modifier.size(20.dp))
            if (label != null) Text(label, color = Color.White, fontSize = 14.sp, fontWeight = FontWeight.SemiBold)
        }
    }
}

@Composable
fun GradientButton(text: String, icon: ImageVector, onClick: () -> Unit, modifier: Modifier = Modifier) {
    val src = remember { MutableInteractionSource() }
    val pressed by src.collectIsPressedAsState()
    val scale by animateFloatAsState(
        if (pressed) 0.95f else 1f,
        spring(Spring.DampingRatioMediumBouncy), label = "grad"
    )
    Box(
        modifier.height(52.dp).scale(scale)
            .clip(RoundedCornerShape(50))
            .background(Brush.horizontalGradient(listOf(Cyan, Violet, Pink)))
            .clickable(interactionSource = src, indication = null, onClick = onClick),
        contentAlignment = Alignment.Center
    ) {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Icon(icon, null, tint = Color.White)
            Text(text, color = Color.White, fontWeight = FontWeight.Bold, fontSize = 16.sp)
        }
    }
}

// ---------- Seek bar ----------
@Composable
fun GlassSeekBar(
    progress: Float,
    buffered: Float,
    onScrub: (Float) -> Unit,
    onScrubEnd: () -> Unit,
    modifier: Modifier = Modifier
) {
    var width by remember { mutableFloatStateOf(1f) }
    var pressed by remember { mutableStateOf(false) }
    val thumb by animateDpAsState(if (pressed) 24.dp else 14.dp, spring(Spring.DampingRatioMediumBouncy), label = "thumb")
    val trackH by animateDpAsState(if (pressed) 9.dp else 5.dp, spring(Spring.DampingRatioMediumBouncy), label = "track")

    Box(
        modifier
            .height(38.dp)
            .onSizeChanged { width = it.width.toFloat().coerceAtLeast(1f) }
            .pointerInput(Unit) {
                detectTapGestures(onPress = { o ->
                    pressed = true
                    onScrub((o.x / width).coerceIn(0f, 1f))
                    tryAwaitRelease()
                    pressed = false
                    onScrubEnd()
                })
            }
            .pointerInput(Unit) {
                detectHorizontalDragGestures(
                    onDragStart = { pressed = true },
                    onDragEnd = { pressed = false; onScrubEnd() },
                    onDragCancel = { pressed = false; onScrubEnd() },
                    onHorizontalDrag = { change, _ -> onScrub((change.position.x / width).coerceIn(0f, 1f)) }
                )
            }
            .drawBehind {
                val cy = size.height / 2
                val th = trackH.toPx()
                val r = CornerRadius(th / 2)
                drawRoundRect(Color.White.copy(0.18f), Offset(0f, cy - th / 2), Size(size.width, th), r)
                drawRoundRect(Color.White.copy(0.30f), Offset(0f, cy - th / 2), Size(size.width * buffered.coerceIn(0f, 1f), th), r)
                val px = size.width * progress.coerceIn(0f, 1f)
                drawRoundRect(
                    Brush.horizontalGradient(listOf(Cyan, Violet, Pink), 0f, size.width),
                    Offset(0f, cy - th / 2), Size(px, th), r
                )
                drawCircle(Violet.copy(0.35f), thumb.toPx() * 0.95f, Offset(px, cy))
                drawCircle(Color.White, thumb.toPx() / 2, Offset(px, cy))
            }
    )
}

// ---------- Animated aurora background ----------
@Composable
fun AuroraBackground(modifier: Modifier = Modifier, content: @Composable BoxScope.() -> Unit) {
    val t = rememberInfiniteTransition(label = "aurora")
    val a by t.animateFloat(0f, 1f, infiniteRepeatable(tween(14000, easing = LinearEasing), RepeatMode.Reverse), label = "a")
    val b by t.animateFloat(1f, 0f, infiniteRepeatable(tween(18000, easing = LinearEasing), RepeatMode.Reverse), label = "b")
    Box(
        modifier.background(Bg).drawBehind {
            blob(Violet, Offset(size.width * (0.15f + 0.6f * a), size.height * (0.15f + 0.3f * b)), size.minDimension * 0.8f)
            blob(Cyan, Offset(size.width * (0.85f - 0.6f * a), size.height * (0.55f + 0.2f * a)), size.minDimension * 0.7f)
            blob(Pink, Offset(size.width * (0.3f + 0.4f * b), size.height * (0.9f - 0.3f * a)), size.minDimension * 0.65f)
        },
        content = content
    )
}

private fun DrawScope.blob(color: Color, center: Offset, radius: Float) {
    drawCircle(Brush.radialGradient(listOf(color.copy(0.45f), Color.Transparent), center, radius), radius, center)
}

// ---------- Home screen ----------
@Composable
fun HomeScreen(onPlay: (Uri) -> Unit, onPick: () -> Unit) {
    var url by remember { mutableStateOf("") }
    var show by remember { mutableStateOf(false) }
    LaunchedEffect(Unit) { show = true }

    AuroraBackground(Modifier.fillMaxSize()) {
        AnimatedVisibility(
            show,
            modifier = Modifier.align(Alignment.Center),
            enter = slideInVertically(tween(800, easing = FastOutSlowInEasing)) { it / 3 } + fadeIn(tween(800))
        ) {
            Glass(Modifier.padding(24.dp).widthIn(max = 480.dp).fillMaxWidth(), RoundedCornerShape(32.dp)) {
                Column(Modifier.padding(24.dp), verticalArrangement = Arrangement.spacedBy(16.dp)) {
                    Text("Glass Player", color = Color.White, fontSize = 30.sp, fontWeight = FontWeight.Bold)
                    Text("Paste a link (MP4 / HLS / DASH) or pick a video from your phone.", color = Color.White.copy(0.7f))
                    OutlinedTextField(
                        value = url,
                        onValueChange = { url = it },
                        singleLine = true,
                        placeholder = { Text("https://…/video.m3u8", color = Color.White.copy(0.4f), maxLines = 1, overflow = TextOverflow.Ellipsis) },
                        shape = RoundedCornerShape(20.dp),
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
                    Box(Modifier.fillMaxWidth(), contentAlignment = Alignment.Center) {
                        GlassChip(onPick, icon = Icons.Rounded.FolderOpen, label = "Pick from device")
                    }
                }
            }
        }
    }
}
