package com.cineo.mobile.ui.components

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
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
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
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
import com.cineo.mobile.ui.theme.LocalCineoPalette

@Composable
fun CineoWordmark(modifier: Modifier = Modifier, fontSize: Int = 22) {
    val palette = LocalCineoPalette.current
    val labelSize = (fontSize * 0.75f).sp
    Row(modifier = modifier, verticalAlignment = Alignment.CenterVertically) {
        Text("M", color = palette.textPrimary, fontSize = labelSize, fontWeight = FontWeight.Black)
        Box(
            modifier = Modifier.size((fontSize * 0.77f).dp).border(
                2.5.dp,
                Brush.sweepGradient(listOf(Color(0xFF3B82F6), Color(0xFF8B5CF6), Color(0xFFEC4899), Color(0xFF3B82F6))),
                CircleShape,
            ),
            contentAlignment = Alignment.Center,
        ) {
            Icon(Icons.Rounded.PlayArrow, contentDescription = null, tint = palette.textPrimary, modifier = Modifier.size((fontSize * 0.49f).dp))
        }
        Text("NKEYBALLZ", color = palette.textPrimary, fontSize = labelSize, fontWeight = FontWeight.Black)
        Spacer(Modifier.width(5.dp))
        Text("TV", color = palette.accent, fontSize = (fontSize * 0.7f).sp, fontWeight = FontWeight.Black)
    }
}

@Composable
fun CinematicArtwork(
    url: String?,
    title: String,
    accentHex: Long,
    secondaryAccentHex: Long,
    modifier: Modifier = Modifier,
    showTypographyFallback: Boolean = true,
    imageAlignment: Alignment = Alignment.TopCenter,
    decodeWidthDp: Dp = 180.dp,
    decodeHeightDp: Dp = 260.dp,
) {
    val primary = Color(accentHex)
    val context = LocalContext.current
    val density = LocalDensity.current
    if (!url.isNullOrBlank()) {
        val widthPx = with(density) { decodeWidthDp.roundToPx().coerceAtLeast(120) }
        val heightPx = with(density) { decodeHeightDp.roundToPx().coerceAtLeast(120) }
        val request = remember(url, widthPx, heightPx) {
            ImageRequest.Builder(context)
                .data(url)
                .size(widthPx, heightPx)
                .allowRgb565(true)
                .build()
        }
        // Single flat placeholder color underneath loaded images (zero hidden gradient overdraw).
        Box(modifier = modifier.background(primary.copy(alpha = 0.2f))) {
            AsyncImage(
                model = request,
                contentDescription = title,
                contentScale = ContentScale.Crop,
                alignment = imageAlignment,
                modifier = Modifier.fillMaxSize(),
            )
        }
    } else {
        val secondary = Color(secondaryAccentHex)
        Box(
            modifier = modifier.background(
                Brush.linearGradient(
                    colors = listOf(primary, secondary, Color(0xFF0A0D16)),
                ),
            ),
        ) {
            if (showTypographyFallback) {
                Column(
                    modifier = Modifier
                        .align(Alignment.BottomStart)
                        .padding(12.dp),
                ) {
                    Text(
                        text = title.uppercase(),
                        color = Color.White.copy(alpha = 0.9f),
                        fontWeight = FontWeight.Black,
                        fontSize = 13.sp,
                        letterSpacing = 0.8.sp,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
            }
        }
    }
}

@Composable
fun PosterCard(
    item: VodItem,
    width: Dp = 128.dp,
    height: Dp = 186.dp,
    rank: Int? = null,
    onClick: () -> Unit,
) {
    val palette = LocalCineoPalette.current
    val shape = RoundedCornerShape(14.dp)

    Column(
        modifier = Modifier
            .width(if (rank != null) width + 24.dp else width)
            .clickable(onClick = onClick),
    ) {
        Box(modifier = Modifier.height(height)) {
            if (rank != null) {
                Text(
                    text = rank.toString(),
                    color = if (palette.isDark) palette.textSecondary.copy(alpha = 0.28f) else palette.accent,
                    fontSize = 72.sp,
                    fontWeight = FontWeight.Black,
                    modifier = Modifier
                        .align(Alignment.BottomStart)
                        .padding(bottom = 0.dp),
                )
            }
            Box(
                modifier = Modifier
                    .align(Alignment.CenterEnd)
                    .width(width)
                    .height(height)
                    .clip(shape)
                    .border(BorderStroke(0.5.dp, palette.border.copy(alpha = 0.5f)), shape),
            ) {
                CinematicArtwork(
                    url = item.posterUrl,
                    title = item.cleanTitle,
                    accentHex = item.accentHex,
                    secondaryAccentHex = item.secondaryAccentHex,
                    decodeWidthDp = width,
                    decodeHeightDp = height,
                    modifier = Modifier.fillMaxSize(),
                )
                Box(
                    modifier = Modifier
                        .fillMaxSize()
                        .background(
                            Brush.verticalGradient(
                                colors = listOf(Color(0x40000000), Color.Transparent, Color(0x99000000)),
                            ),
                        ),
                )
                if (item.isNew) {
                    Surface(
                        color = palette.badgeNew,
                        shape = RoundedCornerShape(6.dp),
                        modifier = Modifier
                            .align(Alignment.TopStart)
                            .padding(8.dp),
                    ) {
                        Text(
                            text = "NEW",
                            color = Color.White,
                            fontSize = 9.sp,
                            fontWeight = FontWeight.ExtraBold,
                            modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp),
                        )
                    }
                }
                item.rating?.let { score ->
                    Surface(
                        color = Color(0xB30F172A),
                        shape = RoundedCornerShape(6.dp),
                        modifier = Modifier
                            .align(Alignment.TopEnd)
                            .padding(8.dp),
                    ) {
                        Row(
                            modifier = Modifier.padding(horizontal = 5.dp, vertical = 2.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Icon(Icons.Rounded.Star, null, tint = palette.starGold, modifier = Modifier.size(10.dp))
                            Spacer(Modifier.width(2.dp))
                            Text(
                                text = String.format("%.1f", score),
                                color = Color.White,
                                fontSize = 10.sp,
                                fontWeight = FontWeight.Bold,
                            )
                        }
                    }
                }
                if (item.qualityTag.isNotBlank() || item.languageCode == "EN" || item.languageCode == "ES" || item.sourceCount > 1) {
                    val bottomTag = buildList {
                        if (item.languageCode == "EN" || item.languageCode == "ES") add(item.languageCode)
                        if (item.qualityTag.isNotBlank()) add(item.qualityTag)
                        if (item.sourceCount > 1) add("${item.sourceCount}×")
                    }.joinToString(" • ")
                    Surface(
                        color = Color(0xBB0F172A),
                        shape = RoundedCornerShape(6.dp),
                        modifier = Modifier
                            .align(Alignment.BottomStart)
                            .padding(8.dp),
                    ) {
                        Text(
                            text = bottomTag,
                            color = Color.White,
                            fontSize = 9.sp,
                            fontWeight = FontWeight.SemiBold,
                            modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp),
                        )
                    }
                }
            }
        }
        Spacer(Modifier.height(6.dp))
        Text(
            text = item.cleanTitle + (item.year?.let { " ($it)" } ?: ""),
            color = palette.textPrimary,
            fontSize = 12.sp,
            fontWeight = FontWeight.SemiBold,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.padding(start = if (rank != null) 24.dp else 0.dp),
        )
        Text(
            text = item.metadataSource,
            color = palette.textSecondary,
            fontSize = 10.sp,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.padding(start = if (rank != null) 24.dp else 0.dp),
        )
    }
}

@Composable
fun SectionHeader(title: String, actionLabel: String = "See all", onAction: (() -> Unit)? = null) {
    val palette = LocalCineoPalette.current
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 16.dp),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(
            text = "$title ›",
            color = palette.textPrimary,
            fontSize = 17.sp,
            fontWeight = FontWeight.Bold,
        )
        if (onAction != null) {
            Text(
                text = actionLabel,
                color = palette.accent,
                fontSize = 12.sp,
                fontWeight = FontWeight.SemiBold,
                modifier = Modifier.clickable(onClick = onAction),
            )
        }
    }
}
