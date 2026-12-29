package com.cineo.tv.ui.components

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.focusable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.Star
import androidx.compose.material3.Icon
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import coil.compose.AsyncImage
import coil.request.ImageRequest
import com.cineo.core.model.VodItem
import com.cineo.tv.ui.theme.LocalTvPalette

private val TvCardShape = RoundedCornerShape(12.dp)
private val TvPillShape = RoundedCornerShape(50)
private val TvBadgeShape = RoundedCornerShape(6.dp)
private val StarBg = Color(0xCC0F172A)
private val UnfocusedBtnBg = Color(0xAA1E293B)

@Composable
fun TvLogoMark(size: Dp = 36.dp) {
    Box(
        modifier = Modifier
            .size(size)
            .clip(CircleShape)
            .border(
                width = 3.dp,
                brush = Brush.sweepGradient(
                    listOf(Color(0xFF3B82F6), Color(0xFF8B5CF6), Color(0xFFEC4899), Color(0xFF3B82F6)),
                ),
                shape = CircleShape,
            ),
        contentAlignment = Alignment.Center,
    ) {
        Icon(Icons.Rounded.PlayArrow, null, tint = LocalTvPalette.current.textPrimary, modifier = Modifier.size(size * 0.55f))
    }
}

/**
 * Low-RAM optimized artwork renderer for 2 GB Android TV boxes:
 * - Downsamples images to exact target pixel bounds (no 2000x3000 bitmap bloat)
 * - Uses RGB_565 decoding (50% RAM reduction)
 * - Avoids expensive radial/linear gradient overdraw when an image URL is present
 */
@Composable
fun TvArtwork(
    url: String?,
    title: String,
    accentHex: Long,
    secondaryAccentHex: Long,
    modifier: Modifier = Modifier,
    showFallbackTitle: Boolean = false,
    decodeWidthPx: Int = 220,
    decodeHeightPx: Int = 320,
) {
    val context = LocalContext.current
    val baseColor = Color(accentHex)

    if (!url.isNullOrBlank()) {
        val request = remember(url, decodeWidthPx, decodeHeightPx) {
            ImageRequest.Builder(context)
                .data(url)
                .size(decodeWidthPx, decodeHeightPx)
                .allowRgb565(true)
                .crossfade(false)
                .build()
        }
        Box(modifier = modifier.background(baseColor.copy(alpha = 0.25f))) {
            AsyncImage(
                model = request,
                contentDescription = title,
                contentScale = ContentScale.Crop,
                alignment = Alignment.TopCenter,
                modifier = Modifier.fillMaxSize(),
            )
        }
    } else {
        Box(
            modifier = modifier.background(
                Brush.linearGradient(listOf(baseColor, Color(secondaryAccentHex), Color(0xFF070A12))),
            ),
        ) {
            if (showFallbackTitle) {
                Text(
                    text = title.uppercase(),
                    color = Color.White.copy(alpha = 0.92f),
                    fontSize = 13.sp,
                    fontWeight = FontWeight.Black,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier
                        .align(Alignment.BottomStart)
                        .padding(10.dp),
                )
            }
        }
    }
}

@Composable
fun TvFocusButton(
    label: String,
    icon: ImageVector? = null,
    isPrimary: Boolean = false,
    onClick: () -> Unit,
) {
    val palette = LocalTvPalette.current
    var focused by remember { mutableStateOf(false) }

    Surface(
        color = when {
            focused && isPrimary -> Color.White
            isPrimary -> palette.accent
            focused -> palette.surfaceElevated
            else -> UnfocusedBtnBg
        },
        shape = TvPillShape,
        border = BorderStroke(
            width = if (focused) 2.5.dp else 1.dp,
            color = if (focused) palette.focusRing else Color.White.copy(alpha = 0.22f),
        ),
        modifier = Modifier
            .graphicsLayer {
                val s = if (focused) 1.04f else 1f
                scaleX = s
                scaleY = s
            }
            .onFocusChanged { focused = it.isFocused }
            .focusable()
            .clickable(onClick = onClick),
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 20.dp, vertical = 11.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            if (icon != null) {
                Icon(
                    imageVector = icon,
                    contentDescription = null,
                    tint = if (focused && isPrimary) Color(0xFF0F172A) else Color.White,
                    modifier = Modifier.size(18.dp),
                )
            }
            Text(
                text = label,
                color = if (focused && isPrimary) Color(0xFF0F172A) else Color.White,
                fontWeight = FontWeight.Bold,
                fontSize = 14.sp,
                maxLines = 1,
            )
        }
    }
}

@Composable
fun TvPosterCard(
    item: VodItem,
    rank: Int? = null,
    width: Dp = 148.dp,
    height: Dp = 214.dp,
    liteMode: Boolean = false,
    onClick: () -> Unit,
) {
    val palette = LocalTvPalette.current
    val density = LocalDensity.current
    val decodeW = remember(density, width) { with(density) { width.roundToPx().coerceIn(140, 260) } }
    val decodeH = remember(density, height) { with(density) { height.roundToPx().coerceIn(200, 380) } }
    var focused by remember { mutableStateOf(false) }

    Column(
        modifier = Modifier
            .width(if (rank != null) width + 32.dp else width)
            .then(
                if (liteMode) Modifier
                else Modifier.graphicsLayer {
                    val s = if (focused) 1.04f else 1f
                    scaleX = s
                    scaleY = s
                },
            )
            .onFocusChanged { focused = it.isFocused }
            .focusable()
            .clickable(onClick = onClick),
    ) {
        Box(modifier = Modifier.height(height)) {
            if (rank != null) {
                Text(
                    text = rank.toString(),
                    color = if (focused) palette.accent else palette.textSecondary.copy(alpha = 0.35f),
                    fontSize = 78.sp,
                    fontWeight = FontWeight.Black,
                    modifier = Modifier.align(Alignment.BottomStart),
                )
            }
            Box(
                modifier = Modifier
                    .align(Alignment.CenterEnd)
                    .width(width)
                    .height(height)
                    .clip(TvCardShape)
                    .border(
                        width = if (focused) 3.dp else 1.dp,
                        color = if (focused) palette.accent else palette.border.copy(alpha = 0.45f),
                        shape = TvCardShape,
                    ),
            ) {
                TvArtwork(
                    url = item.posterUrl,
                    title = item.cleanTitle,
                    accentHex = item.accentHex,
                    secondaryAccentHex = item.secondaryAccentHex,
                    showFallbackTitle = true,
                    decodeWidthPx = decodeW,
                    decodeHeightPx = decodeH,
                    modifier = Modifier.fillMaxSize(),
                )
                item.rating?.let { r ->
                    Surface(
                        color = StarBg,
                        shape = TvBadgeShape,
                        modifier = Modifier
                            .align(Alignment.TopEnd)
                            .padding(6.dp),
                    ) {
                        Row(
                            modifier = Modifier.padding(horizontal = 5.dp, vertical = 2.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Icon(Icons.Rounded.Star, null, tint = palette.starGold, modifier = Modifier.size(11.dp))
                            Spacer(Modifier.width(2.dp))
                            Text(String.format("%.1f", r), color = Color.White, fontSize = 10.sp, fontWeight = FontWeight.Bold)
                        }
                    }
                }
                if (item.isNew) {
                    Surface(
                        color = palette.accent,
                        shape = TvBadgeShape,
                        modifier = Modifier
                            .align(Alignment.TopStart)
                            .padding(6.dp),
                    ) {
                        Text(
                            text = "NEW",
                            color = Color.White,
                            fontSize = 9.sp,
                            fontWeight = FontWeight.ExtraBold,
                            modifier = Modifier.padding(horizontal = 5.dp, vertical = 2.dp),
                        )
                    }
                }
            }
        }
        Spacer(Modifier.height(5.dp))
        Text(
            text = item.cleanTitle,
            color = if (focused) palette.textPrimary else palette.textSecondary,
            fontSize = 12.sp,
            fontWeight = if (focused) FontWeight.Bold else FontWeight.Medium,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.padding(start = if (rank != null) 32.dp else 0.dp),
        )
    }
}
