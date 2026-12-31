package com.oam.zenithmovies.ui.screens.livetv

import android.content.Context
import android.content.Intent
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.asPaddingValues
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBars
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.itemsIndexed
import androidx.compose.foundation.lazy.grid.rememberLazyGridState
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Podcasts
import androidx.compose.material.icons.rounded.Public
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material.icons.rounded.Tv
import androidx.compose.material.icons.rounded.TvOff
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.painter.ColorPainter
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import coil.compose.AsyncImage
import coil.request.CachePolicy
import coil.request.ImageRequest
import com.kyant.backdrop.Backdrop
import com.kyant.backdrop.backdrops.LayerBackdrop
import com.kyant.backdrop.backdrops.layerBackdrop
import com.kyant.backdrop.backdrops.rememberLayerBackdrop
import com.oam.zenithmovies.core.haptics.ZenithHaptics
import com.oam.zenithmovies.data.livetv.LiveChannel
import com.oam.zenithmovies.data.livetv.LiveTvCountryItem
import com.oam.zenithmovies.data.livetv.LiveTvPlaybackSession
import com.oam.zenithmovies.data.livetv.LiveTvRepository
import com.oam.zenithmovies.ui.common.GridPageSkeleton
import com.oam.zenithmovies.ui.common.LiquidGlassCardItem
import com.oam.zenithmovies.ui.common.LiquidGlassFilterChipBar
import com.oam.zenithmovies.ui.common.LiquidGlassIconButton
import com.oam.zenithmovies.ui.common.LiquidGlassModalOverlay
import com.oam.zenithmovies.ui.common.LiquidGlassSearchField
import com.oam.zenithmovies.ui.common.ScreenHeaderPill
import com.oam.zenithmovies.ui.common.ZenithToastManager
import com.oam.zenithmovies.ui.common.animatedGridCard
import com.oam.zenithmovies.ui.common.liquidGlassSurface
import com.oam.zenithmovies.ui.common.rememberEffectiveScrollAnimationConfig
import com.oam.zenithmovies.ui.common.rememberScrollMotionState
import com.oam.zenithmovies.ui.screens.main.floatingBottomBarClearance
import com.oam.zenithmovies.ui.screens.player.PlayerActivity
import com.oam.zenithmovies.ui.screens.player.ZenithBufferingIndicator
import com.oam.zenithmovies.ui.theme.ZenithTheme
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

@Composable
fun ChannelLogoImage(
    logoUrl: String?,
    contentDescription: String?,
    modifier: Modifier = Modifier,
    placeholderColor: Color = ZenithTheme.colors.surfaceVariant,
    contentScale: ContentScale = ContentScale.Fit
) {
    if (!logoUrl.isNullOrBlank()) {
        val context = LocalContext.current
        val imageRequest = remember(logoUrl) {
            val referer = when {
                logoUrl.contains("lyngsat", ignoreCase = true) -> "https://www.lyngsat.com/"
                logoUrl.contains("wikimedia", ignoreCase = true) -> "https://commons.wikimedia.org/"
                logoUrl.contains("wikia", ignoreCase = true) ||
                    logoUrl.contains("fandom", ignoreCase = true) -> "https://www.fandom.com/"
                else -> "https://google.com/"
            }
            ImageRequest.Builder(context)
                .data(logoUrl)
                .setHeader("User-Agent", LiveTvRepository.DEFAULT_USER_AGENT)
                .setHeader("Referer", referer)
                .memoryCacheKey(logoUrl)
                .diskCacheKey(logoUrl)
                .memoryCachePolicy(CachePolicy.ENABLED)
                .diskCachePolicy(CachePolicy.ENABLED)
                .networkCachePolicy(CachePolicy.ENABLED)
                .crossfade(false)
                .build()
        }
        AsyncImage(
            model = imageRequest,
            contentDescription = contentDescription,
            modifier = modifier,
            contentScale = contentScale,
            placeholder = ColorPainter(placeholderColor),
            error = ColorPainter(placeholderColor)
        )
    }
}

private fun channelIdentityKey(channel: LiveChannel): String =
    "${channel.id}|${channel.streamUrl}|${channel.name}"

@Composable
fun LiveTvScreen() {
    val context = LocalContext.current
    val zenithColors = ZenithTheme.colors
    val prefs = remember { context.getSharedPreferences("zenith_livetv_prefs", Context.MODE_PRIVATE) }
    val coroutineScope = rememberCoroutineScope()

    var selectedCountryCode by remember {
        mutableStateOf(prefs.getString("selected_country_code", "IN_GEO") ?: "IN_GEO")
    }
    var selectedCountryName by remember {
        mutableStateOf(prefs.getString("selected_country_name", "India Geo-Locked") ?: "India Geo-Locked")
    }
    var selectedCountryFlag by remember {
        mutableStateOf(prefs.getString("selected_country_flag", "🇮🇳") ?: "🇮🇳")
    }

    var reloadTrigger by remember { mutableIntStateOf(0) }
    var channels by remember(selectedCountryCode) {
        val memTime = LiveTvRepository.channelsMemoryFetchTime[selectedCountryCode] ?: 0L
        val appUpdateMs = LiveTvRepository.resolveAppLastUpdateTimeMs(context)
        val memAfterUpdate = appUpdateMs <= 0L || memTime >= appUpdateMs
        val isMemValid = memAfterUpdate &&
            memTime > 0L &&
            (System.currentTimeMillis() - memTime) <= LiveTvRepository.CHANNELS_CACHE_EXPIRY_MS
        val memList = LiveTvRepository.cachedChannelsByCountry[selectedCountryCode].orEmpty()
        val initialList = if (isMemValid && !LiveTvRepository.isIncompleteChannelCache(selectedCountryCode, memList)) {
            memList
        } else {
            emptyList()
        }
        mutableStateOf(initialList)
    }
    var isLoading by remember(selectedCountryCode) { mutableStateOf(channels.isEmpty()) }
    var isRefreshing by remember { mutableStateOf(false) }
    var errorMessage by remember { mutableStateOf<String?>(null) }
    var selectedCategory by remember { mutableStateOf("All") }
    var searchQuery by remember { mutableStateOf("") }
    var showCountryDialog by remember { mutableStateOf(false) }

    LaunchedEffect(Unit) {
        withContext(Dispatchers.IO) {
            LiveTvRepository.warmFallbackKeysIfNeeded()
        }
    }

    LaunchedEffect(selectedCountryCode, reloadTrigger) {
        errorMessage = null
        selectedCategory = "All"
        val forceRefresh = reloadTrigger > 0

        if (!forceRefresh) {
            val cached = withContext(Dispatchers.IO) {
                LiveTvRepository.getCachedChannels(context, selectedCountryCode)
            }
            if (cached.channels.isNotEmpty()) {
                channels = cached.channels
                isLoading = false
                if (cached.isFresh) {
                    return@LaunchedEffect
                }
            } else {
                isLoading = true
            }
        } else {
            if (channels.isEmpty()) isLoading = true else isRefreshing = true
        }

        val showPartial = channels.isEmpty()
        val mainHandler = android.os.Handler(android.os.Looper.getMainLooper())
        try {
            val fetchedChannels = withContext(Dispatchers.IO) {
                LiveTvRepository.fetchChannelsForCountry(
                    selectedCountryCode = selectedCountryCode,
                    selectedCountryName = selectedCountryName,
                    onPartialAppend = if (showPartial) {
                        { soFar ->
                            mainHandler.post {
                                channels = soFar
                                isLoading = false
                            }
                        }
                    } else {
                        null
                    }
                )
            }
            if (fetchedChannels.isNotEmpty()) {
                val isIncomplete = LiveTvRepository.isIncompleteChannelCache(selectedCountryCode, fetchedChannels)
                if (!isIncomplete || fetchedChannels.size >= channels.size) {
                    channels = fetchedChannels
                }
                withContext(Dispatchers.IO) {
                    LiveTvRepository.saveChannelsToCache(context, selectedCountryCode, fetchedChannels)
                }
                if (forceRefresh) {
                    ZenithToastManager.show(context, "Loaded ${fetchedChannels.size} channels")
                }
            } else if (channels.isEmpty()) {
                errorMessage = "No channels available for $selectedCountryName"
            }
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            if (channels.isEmpty()) {
                errorMessage = e.localizedMessage ?: "Failed to load channels"
            }
        } finally {
            isLoading = false
            isRefreshing = false
        }
    }

    val categories = remember(channels) {
        val list = mutableListOf("All")
        val parsed = channels.map { it.category }
            .filter { it.isNotBlank() && !it.equals("general", ignoreCase = true) }
            .distinct()
            .toMutableList()
        if (channels.any { it.category.equals("Kids", ignoreCase = true) || LiveTvRepository.isKidsChannel(it.name, it.category) } &&
            !parsed.any { it.equals("Kids", ignoreCase = true) }
        ) {
            parsed.add("Kids")
        }
        if (channels.any { it.category.equals("News", ignoreCase = true) || LiveTvRepository.isNewsChannel(it.name, it.category) } &&
            !parsed.any { it.equals("News", ignoreCase = true) }
        ) {
            parsed.add("News")
        }
        parsed.sort()
        list.addAll(parsed)
        list
    }

    val selectedCategoryIndex = remember(categories, selectedCategory) {
        categories.indexOf(selectedCategory).coerceAtLeast(0)
    }

    val filteredChannels = remember(channels, selectedCategory, searchQuery) {
        val matched = channels.filter { ch ->
            val matchesCategory = when (selectedCategory) {
                "All" -> true
                "Kids" -> ch.category.equals("Kids", ignoreCase = true) ||
                    LiveTvRepository.isKidsChannel(ch.name, ch.category)
                "News" -> ch.category.equals("News", ignoreCase = true) ||
                    LiveTvRepository.isNewsChannel(ch.name, ch.category)
                else -> ch.category.equals(selectedCategory, ignoreCase = true)
            }
            val matchesSearch = searchQuery.isBlank() ||
                ch.name.contains(searchQuery, ignoreCase = true) ||
                ch.category.contains(searchQuery, ignoreCase = true)
            matchesCategory && matchesSearch
        }
        if (selectedCategory.equals("News", ignoreCase = true)) {
            matched.distinctBy { it.name.lowercase().trim() to it.streamUrl }
        } else {
            matched
        }
    }

    val stableKeys = remember(filteredChannels) {
        val counts = HashMap<String, Int>(filteredChannels.size)
        filteredChannels.map { ch ->
            val base = channelIdentityKey(ch)
            val occ = counts[base] ?: 0
            counts[base] = occ + 1
            if (occ == 0) base else "$base#$occ"
        }
    }

    val gridState = rememberLazyGridState()
    val gridBackdrop = rememberLayerBackdrop()
    val modalBackdrop = rememberLayerBackdrop()
    val density = LocalDensity.current
    val statusBarTop = WindowInsets.statusBars.asPaddingValues().calculateTopPadding()
    var headerHeightDp by remember { mutableStateOf(statusBarTop + 148.dp) }
    val scrollAnimConfig = rememberEffectiveScrollAnimationConfig()
    val scrollMotion = rememberScrollMotionState(gridState.isScrollInProgress, scrollAnimConfig.enabled)
    val columnCount = 3

    Box(modifier = Modifier.fillMaxSize()) {
        Box(
            modifier = Modifier
                .fillMaxSize()
                .layerBackdrop(modalBackdrop)
                .background(zenithColors.background)
        ) {
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .layerBackdrop(gridBackdrop)
            ) {
                when {
                    isLoading && channels.isEmpty() -> {
                        Box(
                            modifier = Modifier
                                .fillMaxSize()
                                .padding(top = headerHeightDp)
                        ) {
                            GridPageSkeleton(showSearchBar = false)
                        }
                    }
                    errorMessage != null && channels.isEmpty() -> {
                        Box(
                            modifier = Modifier
                                .fillMaxSize()
                                .padding(top = headerHeightDp, bottom = floatingBottomBarClearance(), start = 24.dp, end = 24.dp),
                            contentAlignment = Alignment.Center
                        ) {
                            Column(horizontalAlignment = Alignment.CenterHorizontally) {
                                Icon(
                                    imageVector = Icons.Rounded.TvOff,
                                    contentDescription = null,
                                    tint = zenithColors.accent,
                                    modifier = Modifier.size(48.dp)
                                )
                                Spacer(modifier = Modifier.height(10.dp))
                                Text(
                                    text = "Could Not Load Channels",
                                    color = zenithColors.textPrimary,
                                    fontWeight = FontWeight.Bold,
                                    fontSize = 17.sp
                                )
                                Spacer(modifier = Modifier.height(4.dp))
                                Text(
                                    text = errorMessage.orEmpty(),
                                    color = zenithColors.textSecondary,
                                    fontSize = 13.sp,
                                    textAlign = TextAlign.Center
                                )
                                Spacer(modifier = Modifier.height(16.dp))
                                Button(
                                    onClick = { reloadTrigger++ },
                                    colors = ButtonDefaults.buttonColors(containerColor = zenithColors.accent),
                                    shape = RoundedCornerShape(14.dp)
                                ) {
                                    Text("Retry", color = zenithColors.onAccent, fontWeight = FontWeight.Bold)
                                }
                            }
                        }
                    }
                    filteredChannels.isEmpty() -> {
                        Box(
                            modifier = Modifier
                                .fillMaxSize()
                                .padding(top = headerHeightDp, bottom = floatingBottomBarClearance()),
                            contentAlignment = Alignment.Center
                        ) {
                            Column(horizontalAlignment = Alignment.CenterHorizontally) {
                                Icon(
                                    imageVector = Icons.Rounded.TvOff,
                                    contentDescription = null,
                                    tint = zenithColors.textSecondary,
                                    modifier = Modifier.size(46.dp)
                                )
                                Spacer(modifier = Modifier.height(8.dp))
                                Text(
                                    text = "No channels found",
                                    color = zenithColors.textSecondary,
                                    fontSize = 15.sp,
                                    fontWeight = FontWeight.Medium
                                )
                            }
                        }
                    }
                    else -> {
                        LazyVerticalGrid(
                            state = gridState,
                            columns = GridCells.Fixed(columnCount),
                            contentPadding = PaddingValues(
                                start = 14.dp,
                                end = 14.dp,
                                top = headerHeightDp + 6.dp,
                                bottom = floatingBottomBarClearance()
                            ),
                            horizontalArrangement = Arrangement.spacedBy(10.dp),
                            verticalArrangement = Arrangement.spacedBy(12.dp),
                            modifier = Modifier.fillMaxSize()
                        ) {
                            itemsIndexed(
                                items = filteredChannels,
                                key = { index, _ -> stableKeys[index] }
                            ) { index, channel ->
                                LiveChannelCard(
                                    channel = channel,
                                    onClick = {
                                        ZenithHaptics.click(context)
                                        PlayerActivity.launchLiveTv(
                                            context = context,
                                            initialChannel = channel,
                                            channels = filteredChannels
                                        )
                                    },
                                    modifier = Modifier.animatedGridCard(
                                        gridState = gridState,
                                        itemKey = stableKeys[index],
                                        itemIndex = index,
                                        columnIndex = index % columnCount,
                                        totalColumns = columnCount,
                                        motionState = scrollMotion,
                                        enabled = scrollAnimConfig.enabled,
                                        style = scrollAnimConfig.style
                                    )
                                )
                            }
                        }
                    }
                }
            }

            // Floating Frosted Header: Title + Count + Refresh + Country Picker + Search + Category Chips
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .onSizeChanged { size ->
                        headerHeightDp = with(density) { size.height.toDp() }
                    }
                    .background(
                        Brush.verticalGradient(
                            colors = listOf(
                                zenithColors.headerScrim,
                                zenithColors.headerScrim.copy(alpha = 0.68f),
                                Color.Transparent
                            )
                        )
                    )
                    .statusBarsPadding()
                    .padding(top = 8.dp, bottom = 6.dp)
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween,
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 16.dp, vertical = 4.dp)
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        ScreenHeaderPill(
                            title = "Live TV",
                            icon = Icons.Rounded.Podcasts,
                            backdrop = gridBackdrop
                        )
                        if (channels.isNotEmpty()) {
                            Box(
                                modifier = Modifier
                                    .clip(RoundedCornerShape(50))
                                    .liquidGlassSurface(
                                        backdrop = gridBackdrop,
                                        shape = RoundedCornerShape(50),
                                        blurRadius = 10.dp,
                                        refractionHeight = 7.dp,
                                        refractionAmount = 14.dp,
                                        surfaceTint = zenithColors.glassSurfaceTint,
                                        fallbackTint = zenithColors.glassFallbackTint,
                                        highlightAlpha = 0.45f,
                                        shadowRadius = 8.dp,
                                        shadowAlpha = 0.25f
                                    )
                                    .padding(horizontal = 10.dp, vertical = 6.dp)
                            ) {
                                Text(
                                    text = "${filteredChannels.size}",
                                    color = zenithColors.textSecondary,
                                    fontSize = 12.sp,
                                    fontWeight = FontWeight.SemiBold
                                )
                            }
                        }
                    }

                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        if (isRefreshing) {
                            Box(
                                modifier = Modifier
                                    .size(38.dp)
                                    .clip(CircleShape)
                                    .background(zenithColors.surface),
                                contentAlignment = Alignment.Center
                            ) {
                                CircularProgressIndicator(
                                    color = zenithColors.accent,
                                    strokeWidth = 2.dp,
                                    modifier = Modifier.size(18.dp)
                                )
                            }
                        } else {
                            LiquidGlassIconButton(
                                icon = Icons.Rounded.Refresh,
                                contentDescription = "Refresh Channels",
                                backdrop = gridBackdrop,
                                size = 38.dp,
                                iconSize = 19.dp,
                                onClick = {
                                    ZenithHaptics.tick(context)
                                    reloadTrigger++
                                }
                            )
                        }

                        CountrySelectorPill(
                            flag = selectedCountryFlag,
                            code = selectedCountryCode,
                            backdrop = gridBackdrop,
                            onClick = {
                                ZenithHaptics.tick(context)
                                showCountryDialog = true
                            }
                        )
                    }
                }

                LiquidGlassSearchField(
                    query = searchQuery,
                    onQueryChange = { searchQuery = it },
                    placeholder = "Search ${channels.size} live channels...",
                    backdrop = gridBackdrop,
                    modifier = Modifier.padding(horizontal = 16.dp, vertical = 4.dp)
                )

                if (categories.size > 1) {
                    LiquidGlassFilterChipBar(
                        labels = categories,
                        selectedIndex = selectedCategoryIndex,
                        backdrop = gridBackdrop,
                        onSelected = { idx ->
                            selectedCategory = categories.getOrElse(idx) { "All" }
                            coroutineScope.launch { gridState.scrollToItem(0) }
                        }
                    )
                }
            }
        }

        if (showCountryDialog) {
            SelectCountryModal(
                backdrop = modalBackdrop,
                currentSelectedCode = selectedCountryCode,
                onDismiss = { showCountryDialog = false },
                onSelectCountry = { country ->
                    selectedCountryCode = country.code
                    selectedCountryName = country.name
                    selectedCountryFlag = country.flag ?: "🌐"
                    prefs.edit()
                        .putString("selected_country_code", country.code)
                        .putString("selected_country_name", country.name)
                        .putString("selected_country_flag", country.flag ?: "🌐")
                        .apply()
                    showCountryDialog = false
                }
            )
        }
    }
}

@Composable
private fun CountrySelectorPill(
    flag: String,
    code: String,
    backdrop: Backdrop,
    onClick: () -> Unit
) {
    val zenithColors = ZenithTheme.colors
    val pillShape = RoundedCornerShape(50)
    val label = when (code) {
        "IN_GEO" -> "IN"
        "AF" -> "Global"
        else -> code
    }
    Row(
        verticalAlignment = Alignment.CenterVertically,
        modifier = Modifier
            .height(38.dp)
            .liquidGlassSurface(
                backdrop = backdrop,
                shape = pillShape,
                blurRadius = 12.dp,
                refractionHeight = 8.dp,
                refractionAmount = 16.dp,
                surfaceTint = zenithColors.glassSurfaceTint,
                fallbackTint = zenithColors.glassFallbackTint,
                highlightAlpha = if (zenithColors.isDark) 0.58f else 0.45f,
                shadowRadius = 10.dp,
                shadowAlpha = 0.30f
            )
            .clip(pillShape)
            .clickable(onClick = onClick)
            .padding(horizontal = 12.dp)
    ) {
        if (code == "AF") {
            Icon(
                imageVector = Icons.Rounded.Public,
                contentDescription = "Region",
                tint = zenithColors.accent,
                modifier = Modifier.size(16.dp)
            )
        } else {
            Text(text = flag, fontSize = 14.sp)
        }
        Spacer(modifier = Modifier.width(6.dp))
        Text(
            text = label,
            color = zenithColors.textPrimary,
            fontSize = 12.sp,
            fontWeight = FontWeight.Bold,
            maxLines = 1
        )
    }
}

@Composable
private fun LiveChannelCard(
    channel: LiveChannel,
    onClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    val zenithColors = ZenithTheme.colors
    val cardShape = RoundedCornerShape(14.dp)
    val interactionSource = remember { MutableInteractionSource() }
    val isPressed by interactionSource.collectIsPressedAsState()
    val scale by animateFloatAsState(
        targetValue = if (isPressed) 0.96f else 1f,
        animationSpec = tween(durationMillis = 120),
        label = "ChannelCardScale"
    )

    Column(
        modifier = modifier
            .fillMaxWidth()
            .graphicsLayer {
                scaleX = scale
                scaleY = scale
            }
            .clip(cardShape)
            .background(zenithColors.surface)
            .border(BorderStroke(0.85.dp, zenithColors.cardBorder), cardShape)
            .clickable(
                interactionSource = interactionSource,
                indication = null,
                onClick = onClick
            )
            .padding(8.dp),
        horizontalAlignment = Alignment.CenterHorizontally
    ) {
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .height(74.dp)
                .clip(RoundedCornerShape(10.dp))
                .background(
                    if (zenithColors.isDark) {
                        Color.Black.copy(alpha = 0.34f)
                    } else {
                        zenithColors.surfaceVariant
                    }
                ),
            contentAlignment = Alignment.Center
        ) {
            if (!channel.logo.isNullOrBlank()) {
                ChannelLogoImage(
                    logoUrl = channel.logo,
                    contentDescription = channel.name,
                    modifier = Modifier
                        .fillMaxSize()
                        .padding(6.dp),
                    placeholderColor = Color.Transparent,
                    contentScale = ContentScale.Fit
                )
            } else {
                Icon(
                    imageVector = Icons.Rounded.Tv,
                    contentDescription = null,
                    tint = zenithColors.textSecondary,
                    modifier = Modifier.size(28.dp)
                )
            }

            // Crisp small LIVE indicator dot in top-right corner
            Box(
                modifier = Modifier
                    .align(Alignment.TopEnd)
                    .padding(6.dp)
                    .size(7.dp)
                    .clip(CircleShape)
                    .background(zenithColors.accent)
            )
        }

        Spacer(modifier = Modifier.height(7.dp))

        Text(
            text = channel.name,
            fontSize = 11.5.sp,
            fontWeight = FontWeight.SemiBold,
            color = zenithColors.textPrimary,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            textAlign = TextAlign.Center,
            modifier = Modifier.fillMaxWidth()
        )
        Text(
            text = channel.category,
            fontSize = 9.5.sp,
            color = zenithColors.textSecondary,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            textAlign = TextAlign.Center,
            modifier = Modifier.fillMaxWidth()
        )
    }
}

@Composable
private fun SelectCountryModal(
    backdrop: LayerBackdrop,
    currentSelectedCode: String,
    onDismiss: () -> Unit,
    onSelectCountry: (LiveTvCountryItem) -> Unit
) {
    val zenithColors = ZenithTheme.colors
    var countries by remember { mutableStateOf(LiveTvRepository.cachedCountries ?: emptyList()) }
    var isLoading by remember { mutableStateOf(countries.isEmpty()) }
    var countrySearch by remember { mutableStateOf("") }
    val listState = rememberLazyListState()

    LaunchedEffect(Unit) {
        if (countries.isEmpty()) {
            try {
                countries = withContext(Dispatchers.IO) { LiveTvRepository.fetchCountriesList() }
            } catch (e: CancellationException) {
                throw e
            } catch (_: Exception) {
            } finally {
                isLoading = false
            }
        }
    }

    val filtered = remember(countries, countrySearch) {
        if (countrySearch.isBlank()) {
            countries
        } else {
            countries.filter {
                it.name.contains(countrySearch, ignoreCase = true) ||
                    it.code.contains(countrySearch, ignoreCase = true)
            }
        }
    }

    LaunchedEffect(isLoading, filtered.size) {
        if (!isLoading && filtered.isNotEmpty() && countrySearch.isBlank()) {
            val targetIdx = filtered.indexOfFirst { it.code == currentSelectedCode }.coerceAtLeast(0)
            listState.scrollToItem((targetIdx - 2).coerceAtLeast(0))
        }
    }

    LiquidGlassModalOverlay(
        backdrop = backdrop,
        onDismiss = onDismiss,
        cardModifier = Modifier
            .fillMaxWidth()
            .fillMaxHeight(0.80f)
    ) { innerBackdrop ->
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(18.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Column {
                    Text(
                        text = "Select Region / Catalog",
                        fontSize = 18.sp,
                        fontWeight = FontWeight.Bold,
                        color = zenithColors.textPrimary
                    )
                    Text(
                        text = "Switch between India Geo-Locked, Global, or country IPTV",
                        fontSize = 11.5.sp,
                        color = zenithColors.textSecondary
                    )
                }
            }

            Spacer(modifier = Modifier.height(12.dp))

            LiquidGlassSearchField(
                query = countrySearch,
                onQueryChange = { countrySearch = it },
                placeholder = "Search country or code...",
                backdrop = innerBackdrop
            )

            Spacer(modifier = Modifier.height(12.dp))

            if (isLoading) {
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .weight(1f),
                    contentAlignment = Alignment.Center
                ) {
                    ZenithBufferingIndicator(accentColor = zenithColors.accent, size = 56.dp, compact = true)
                }
            } else {
                LazyColumn(
                    state = listState,
                    modifier = Modifier
                        .fillMaxWidth()
                        .weight(1f),
                    verticalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    itemsIndexed(
                        filtered,
                        key = { index, c -> "${c.code}_${c.name}_$index" }
                    ) { _, country ->
                        val isSelected = currentSelectedCode == country.code
                        LiquidGlassCardItem(
                            backdrop = innerBackdrop,
                            isSelected = isSelected,
                            onClick = { onSelectCountry(country) },
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(horizontal = 14.dp, vertical = 12.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.SpaceBetween
                            ) {
                                Row(
                                    verticalAlignment = Alignment.CenterVertically,
                                    modifier = Modifier.weight(1f)
                                ) {
                                    if (country.code == "AF") {
                                        Icon(
                                            imageVector = Icons.Rounded.Public,
                                            contentDescription = null,
                                            tint = zenithColors.accent,
                                            modifier = Modifier.size(20.dp)
                                        )
                                    } else {
                                        Text(text = country.flag ?: "🌐", fontSize = 18.sp)
                                    }
                                    Spacer(modifier = Modifier.width(12.dp))
                                    Text(
                                        text = country.name,
                                        fontSize = 14.5.sp,
                                        color = if (isSelected) zenithColors.accent else zenithColors.textPrimary,
                                        fontWeight = if (isSelected) FontWeight.Bold else FontWeight.Medium,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                }
                                Text(
                                    text = country.code,
                                    fontSize = 12.sp,
                                    color = zenithColors.textSecondary,
                                    fontWeight = FontWeight.SemiBold
                                )
                            }
                        }
                    }
                }
            }

            Spacer(modifier = Modifier.height(10.dp))

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.End
            ) {
                Text(
                    text = "Close",
                    color = zenithColors.accent,
                    fontWeight = FontWeight.Bold,
                    fontSize = 14.sp,
                    modifier = Modifier
                        .clip(RoundedCornerShape(10.dp))
                        .clickable { onDismiss() }
                        .padding(horizontal = 14.dp, vertical = 8.dp)
                )
            }
        }
    }
}
