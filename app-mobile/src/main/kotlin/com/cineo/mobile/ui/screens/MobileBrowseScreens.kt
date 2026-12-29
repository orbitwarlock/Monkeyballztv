package com.cineo.mobile.ui.screens

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.GridItemSpan
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.rounded.Bookmark
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.cineo.core.data.CineoRepository
import com.cineo.core.data.CineoSnapshot
import com.cineo.core.model.MediaKind
import com.cineo.core.model.StreamingService
import com.cineo.core.model.VodItem
import com.cineo.mobile.ui.components.PosterCard
import com.cineo.mobile.ui.theme.LocalCineoPalette

@Composable
fun MobileBrowseScreen(
    title: String,
    kind: MediaKind,
    repository: CineoRepository,
    snapshot: CineoSnapshot,
    onOpenDetail: (VodItem) -> Unit,
) {
    val palette = LocalCineoPalette.current
    val scope = rememberCoroutineScope()
    val categories = remember(snapshot.categories, kind) {
        snapshot.categories.filter { it.kind == kind }.distinctBy { it.cleanName }
    }
    var selectedCategory by remember { mutableStateOf("All") }
    var sortMode by remember { mutableStateOf("Top Rated") }
    var filtered by remember { mutableStateOf<List<VodItem>>(emptyList()) }
    var nextOffset by remember { mutableIntStateOf(0) }
    var hasMore by remember { mutableStateOf(false) }
    var loadingMore by remember { mutableStateOf(false) }
    val pageSize = 120

    LaunchedEffect(snapshot.totalMovieCount, snapshot.totalSeriesCount, kind, selectedCategory, sortMode) {
        val page = repository.queryCatalog(
            kind = kind,
            categoryName = selectedCategory,
            sortMode = sortMode,
            limit = pageSize,
            offset = 0,
        )
        filtered = page
        nextOffset = page.size
        hasMore = page.size >= pageSize
    }

    val totalCount = if (kind == MediaKind.MOVIE) snapshot.totalMovieCount else snapshot.totalSeriesCount

    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(palette.background)
            .padding(top = 16.dp),
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 16.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(title, color = palette.textPrimary, fontSize = 24.sp, fontWeight = FontWeight.Black)
            Spacer(Modifier.weight(1f))
            Text(
                text = if (totalCount > filtered.size) "Showing ${filtered.size} of $totalCount" else "$totalCount titles",
                color = palette.textSecondary,
                fontSize = 12.sp,
            )
        }
        Spacer(Modifier.height(12.dp))
        LazyRow(
            contentPadding = PaddingValues(horizontal = 16.dp),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            item {
                FilterChipPill("All", selectedCategory == "All") { selectedCategory = "All" }
            }
            items(categories) { cat ->
                FilterChipPill(cat.cleanName, selectedCategory == cat.cleanName) { selectedCategory = cat.cleanName }
            }
        }
        Spacer(Modifier.height(8.dp))
        LazyRow(
            contentPadding = PaddingValues(horizontal = 16.dp),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            items(listOf("Top Rated", "Recently Added", "Newest", "A–Z")) { mode ->
                FilterChipPill(mode, sortMode == mode, isSecondary = true) { sortMode = mode }
            }
        }
        Spacer(Modifier.height(12.dp))
        LazyVerticalGrid(
            columns = GridCells.Fixed(3),
            contentPadding = PaddingValues(start = 12.dp, end = 12.dp, bottom = 110.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp),
            horizontalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            items(filtered, key = { it.id }, contentType = { "poster" }) { item ->
                PosterCard(item = item, width = 108.dp, height = 160.dp, onClick = { onOpenDetail(item) })
            }
            if (hasMore && filtered.size < totalCount) {
                item(span = { GridItemSpan(3) }, contentType = "load_more") {
                    Button(
                        onClick = {
                            if (loadingMore) return@Button
                            loadingMore = true
                            scope.launch {
                                val more = repository.queryCatalog(
                                    kind = kind,
                                    categoryName = selectedCategory,
                                    sortMode = sortMode,
                                    limit = pageSize,
                                    offset = nextOffset,
                                )
                                val existingIds = filtered.mapTo(HashSet()) { it.id }
                                val unique = more.filterNot { it.id in existingIds }
                                filtered = filtered + unique
                                nextOffset += more.size
                                hasMore = more.size >= pageSize && unique.isNotEmpty()
                                loadingMore = false
                            }
                        },
                        enabled = !loadingMore,
                        colors = ButtonDefaults.buttonColors(containerColor = palette.surfaceElevated),
                        modifier = Modifier.fillMaxWidth().padding(top = 8.dp),
                    ) {
                        Text(if (loadingMore) "Loading more..." else "Load More ($nextOffset / $totalCount)", color = palette.textPrimary)
                    }
                }
            }
        }
    }
}

@Composable
fun MobileSearchScreen(
    repository: CineoRepository,
    snapshot: CineoSnapshot,
    onOpenDetail: (VodItem) -> Unit,
) {
    val palette = LocalCineoPalette.current
    var query by remember { mutableStateOf("") }
    var results by remember { mutableStateOf<List<VodItem>>(emptyList()) }

    LaunchedEffect(query, snapshot.totalMovieCount, snapshot.totalSeriesCount) {
        if (query.isNotBlank()) delay(180)
        results = repository.queryCatalog(
            searchQuery = query.takeIf { it.isNotBlank() },
            sortMode = "Top Rated",
            limit = 120,
        )
    }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(palette.background)
            .padding(top = 16.dp),
    ) {
        Text(
            "Search VOD",
            color = palette.textPrimary,
            fontSize = 24.sp,
            fontWeight = FontWeight.Black,
            modifier = Modifier.padding(horizontal = 16.dp),
        )
        Spacer(Modifier.height(12.dp))
        OutlinedTextField(
            value = query,
            onValueChange = { query = it },
            placeholder = { Text("Search movies, series, genres, cast...", color = palette.textSecondary) },
            leadingIcon = { Icon(Icons.Rounded.Search, null, tint = palette.textSecondary) },
            singleLine = true,
            shape = RoundedCornerShape(16.dp),
            colors = OutlinedTextFieldDefaults.colors(
                focusedBorderColor = palette.accent,
                unfocusedBorderColor = palette.border,
                focusedContainerColor = palette.surface,
                unfocusedContainerColor = palette.surface,
                focusedTextColor = palette.textPrimary,
                unfocusedTextColor = palette.textPrimary,
            ),
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 16.dp),
        )
        Spacer(Modifier.height(10.dp))
        LazyRow(
            contentPadding = PaddingValues(horizontal = 16.dp),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            items(listOf("Sci-Fi", "Thriller", "Mystery", "4K", "Animation", "Drama")) { tag ->
                FilterChipPill(tag, query.equals(tag, ignoreCase = true), isSecondary = true) {
                    query = if (query.equals(tag, ignoreCase = true)) "" else tag
                }
            }
        }
        Spacer(Modifier.height(14.dp))
        LazyVerticalGrid(
            columns = GridCells.Fixed(3),
            contentPadding = PaddingValues(start = 12.dp, end = 12.dp, bottom = 110.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp),
            horizontalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            items(results, key = { it.id }, contentType = { "poster" }) { item ->
                PosterCard(item = item, width = 108.dp, height = 160.dp, onClick = { onOpenDetail(item) })
            }
        }
    }
}

@Composable
fun MobileMyListScreen(
    snapshot: CineoSnapshot,
    onOpenDetail: (VodItem) -> Unit,
) {
    val palette = LocalCineoPalette.current
    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(palette.background)
            .padding(top = 16.dp),
    ) {
        Text(
            "My List",
            color = palette.textPrimary,
            fontSize = 24.sp,
            fontWeight = FontWeight.Black,
            modifier = Modifier.padding(horizontal = 16.dp),
        )
        Spacer(Modifier.height(4.dp))
        Text(
            "Synced locally • Ready for Trakt & JSON Backup",
            color = palette.textSecondary,
            fontSize = 12.sp,
            modifier = Modifier.padding(horizontal = 16.dp),
        )
        Spacer(Modifier.height(14.dp))
        if (snapshot.watchlistItems.isEmpty()) {
            Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                Column(horizontalAlignment = Alignment.CenterHorizontally) {
                    Icon(Icons.Rounded.Bookmark, null, tint = palette.textSecondary, modifier = Modifier.size(48.dp))
                    Spacer(Modifier.height(8.dp))
                    Text("No saved titles yet", color = palette.textSecondary)
                }
            }
        } else {
            LazyVerticalGrid(
                columns = GridCells.Fixed(3),
                contentPadding = PaddingValues(start = 12.dp, end = 12.dp, bottom = 110.dp),
                verticalArrangement = Arrangement.spacedBy(14.dp),
                horizontalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                items(snapshot.watchlistItems, key = { it.id }, contentType = { "poster" }) { item ->
                    PosterCard(item = item, width = 108.dp, height = 160.dp, onClick = { onOpenDetail(item) })
                }
            }
        }
    }
}

@Composable
fun MobileServiceScreen(
    service: StreamingService,
    repository: CineoRepository,
    hasTmdbKey: Boolean,
    onBack: () -> Unit,
    onOpenDetail: (VodItem) -> Unit,
) {
    val palette = LocalCineoPalette.current
    val brandColor = Color(service.brandHex)
    var items by remember(service) { mutableStateOf<List<VodItem>>(emptyList()) }
    var loading by remember(service) { mutableStateOf(true) }

    LaunchedEffect(service) {
        loading = true
        items = repository.queryByStreamingService(service, limit = 120, useTmdbIfAvailable = hasTmdbKey)
        loading = false
    }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(palette.background)
            .padding(top = 12.dp),
    ) {
        Row(
            modifier = Modifier.fillMaxWidth().padding(horizontal = 12.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            IconButton(onClick = onBack) {
                Icon(Icons.AutoMirrored.Rounded.ArrowBack, "Back", tint = palette.textPrimary)
            }
            Surface(color = brandColor.copy(alpha = 0.25f), shape = RoundedCornerShape(10.dp), border = BorderStroke(1.dp, brandColor)) {
                Text(
                    text = service.displayName,
                    color = palette.textPrimary,
                    fontSize = 18.sp,
                    fontWeight = FontWeight.Black,
                    modifier = Modifier.padding(horizontal = 12.dp, vertical = 5.dp),
                )
            }
            Spacer(Modifier.weight(1f))
            Text("${items.size} titles", color = palette.textSecondary, fontSize = 12.sp, modifier = Modifier.padding(end = 12.dp))
        }
        Spacer(Modifier.height(6.dp))
        Text(
            text = if (hasTmdbKey) "Matched via Xtream categories + TMDB Watch Providers" else "Matched via Xtream categories (add a free TMDB key in Settings for full catalog matching)",
            color = palette.textSecondary,
            fontSize = 11.sp,
            modifier = Modifier.padding(horizontal = 18.dp),
        )
        Spacer(Modifier.height(12.dp))
        when {
            loading -> Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                CircularProgressIndicator(color = brandColor)
            }
            items.isEmpty() -> Box(Modifier.fillMaxSize().padding(32.dp), contentAlignment = Alignment.Center) {
                Text(
                    text = "No ${service.displayName} titles found yet in your playlist. Add a free TMDB API key in Settings to match movies & shows automatically.",
                    color = palette.textSecondary,
                    fontSize = 13.sp,
                )
            }
            else -> LazyVerticalGrid(
                columns = GridCells.Fixed(3),
                contentPadding = PaddingValues(start = 12.dp, end = 12.dp, bottom = 110.dp),
                verticalArrangement = Arrangement.spacedBy(14.dp),
                horizontalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                items(items, key = { it.id }, contentType = { "poster" }) { item ->
                    PosterCard(item = item, width = 108.dp, height = 160.dp, onClick = { onOpenDetail(item) })
                }
            }
        }
    }
}

@Composable
private fun FilterChipPill(label: String, selected: Boolean, isSecondary: Boolean = false, onClick: () -> Unit) {
    val palette = LocalCineoPalette.current
    Surface(
        color = when {
            selected && !isSecondary -> palette.accent
            selected -> palette.accent.copy(alpha = 0.2f)
            else -> palette.surface
        },
        shape = RoundedCornerShape(50),
        border = BorderStroke(0.6.dp, if (selected) palette.accent else palette.border),
        modifier = Modifier.clickable(onClick = onClick),
    ) {
        Text(
            text = label,
            color = when {
                selected && !isSecondary -> Color.White
                selected -> palette.accent
                else -> palette.textSecondary
            },
            fontSize = 12.sp,
            fontWeight = if (selected) FontWeight.Bold else FontWeight.Medium,
            modifier = Modifier.padding(horizontal = 14.dp, vertical = 7.dp),
        )
    }
}
