package com.cineo.tv.ui.components

import androidx.compose.animation.core.animateFloatAsState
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
import androidx.compose.ui.draw.scale
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import coil.compose.AsyncImage
import com.cineo.core.model.VodItem
import com.cineo.tv.ui.theme.LocalTvPalette

@Composable
fun TvLogoMark(size: Dp = 36.dp) {
    Box(
        modifier = Modifier
            .size(size)
            .clip(CircleShape)
            .border(
                width = 3.5.dp,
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

@Composable
fun TvArtwork(
    url: String?,
    title: String,
    accentHex: Long,
    secondaryAccentHex: Long,
    modifier: Modifier = Modifier,
    showFallbackTitle: Boolean = false,
) {
    val primary = Color(accentHex)
    val secondary = Color(secondaryAccentHex)
    Box(
        modifier = modifier.background(
            Brush.linearGradient(listOf(primary, secondary, Color(0xFF070A12))),
        ),
    ) {
        Box(
            modifier = Modifier
                .fillMaxSize()
                .background(Brush.radialGradient(listOf(primary.copy(alpha = 0.55f), Color.Transparent))),
        )
        if (!url.isNullOrBlank()) {
            AsyncImage(
                model = url,
                contentDescription = title,
                contentScale = ContentScale.Crop,
                modifier = Modifier.fillMaxSize(),
            )
        } else if (showFallbackTitle) {
            Text(
                text = title.uppercase(),
                color = Color.White.copy(alpha = 0.92f),
                fontSize = 14.sp,
                fontWeight = FontWeight.Black,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier
                    .align(Alignment.BottomStart)
                    .padding(12.dp),
            )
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
    val scale by animateFloatAsState(if (focused) 1.06f else 1f, label = "tvBtnScale")

    Surface(
        color = when {
            focused && isPrimary -> Color.White
            isPrimary -> palette.accent
            focused -> palette.surfaceElevated
            else -> Color(0xAA1E293B)
        },
        shape = RoundedCornerShape(50),
        border = BorderStroke(
            width = if (focused) 2.5.dp else 1.dp,
            color = if (focused) palette.focusRing else Color.White.copy(alpha = 0.22f),
        ),
        modifier = Modifier
            .scale(scale)
            .onFocusChanged { focused = it.isFocused }
            .focusable()
            .clickable(onClick = onClick),
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 22.dp, vertical = 12.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            if (icon != null) {
                Icon(
                    imageVector = icon,
                    contentDescription = null,
                    tint = if (focused && isPrimary) Color(0xFF0F172A) else Color.White,
                    modifier = Modifier.size(20.dp),
                )
            }
            Text(
                text = label,
                color = if (focused && isPrimary) Color(0xFF0F172A) else Color.White,
                fontWeight = FontWeight.Bold,
                fontSize = 15.sp,
            )
        }
    }
}

@Composable
fun TvPosterCard(
    item: VodItem,
    rank: Int? = null,
    width: Dp = 156.dp,
    height: Dp = 224.dp,
    onClick: () -> Unit,
) {
    val palette = LocalTvPalette.current
    var focused by remember { mutableStateOf(false) }
    val scale by animateFloatAsState(if (focused) 1.06f else 1f, label = "tvPosterScale")

    Column(
        modifier = Modifier
            .width(if (rank != null) width + 34.dp else width)
            .scale(scale)
            .onFocusChanged { focused = it.isFocused }
            .focusable()
            .clickable(onClick = onClick),
    ) {
        Box(modifier = Modifier.height(height)) {
            if (rank != null) {
                Text(
                    text = rank.toString(),
                    color = if (focused) palette.accent else palette.textSecondary.copy(alpha = 0.35f),
                    fontSize = 84.sp,
                    fontWeight = FontWeight.Black,
                    modifier = Modifier.align(Alignment.BottomStart),
                )
            }
            Box(
                modifier = Modifier
                    .align(Alignment.CenterEnd)
                    .width(width)
                    .height(height)
                    .clip(RoundedCornerShape(14.dp))
                    .border(
                        width = if (focused) 3.dp else 1.dp,
                        color = if (focused) palette.accent else palette.border.copy(alpha = 0.5f),
                        shape = RoundedCornerShape(14.dp),
                    ),
            ) {
                TvArtwork(
                    url = item.posterUrl,
                    title = item.cleanTitle,
                    accentHex = item.accentHex,
                    secondaryAccentHex = item.secondaryAccentHex,
                    showFallbackTitle = true,
                    modifier = Modifier.fillMaxSize(),
                )
                item.rating?.let { r ->
                    Surface(
                        color = Color(0xCC0F172A),
                        shape = RoundedCornerShape(6.dp),
                        modifier = Modifier
                            .align(Alignment.TopEnd)
                            .padding(8.dp),
                    ) {
                        Row(
                            modifier = Modifier.padding(horizontal = 6.dp, vertical = 3.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Icon(Icons.Rounded.Star, null, tint = palette.starGold, modifier = Modifier.size(12.dp))
                            Spacer(Modifier.width(3.dp))
                            Text(String.format("%.1f", r), color = Color.White, fontSize = 11.sp, fontWeight = FontWeight.Bold)
                        }
                    }
                }
                if (item.isNew) {
                    Surface(
                        color = palette.accent,
                        shape = RoundedCornerShape(6.dp),
                        modifier = Modifier
                            .align(Alignment.TopStart)
                            .padding(8.dp),
                    ) {
                        Text(
                            text = "NEW",
                            color = Color.White,
                            fontSize = 10.sp,
                            fontWeight = FontWeight.ExtraBold,
                            modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp),
                        )
                    }
                }
            }
        }
        Spacer(Modifier.height(6.dp))
        Text(
            text = item.cleanTitle,
            color = if (focused) palette.textPrimary else palette.textSecondary,
            fontSize = 13.sp,
            fontWeight = if (focused) FontWeight.Bold else FontWeight.Medium,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.padding(start = if (rank != null) 34.dp else 0.dp),
        )
    }
}
