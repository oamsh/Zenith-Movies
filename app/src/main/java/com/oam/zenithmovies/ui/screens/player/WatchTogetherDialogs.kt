package com.oam.zenithmovies.ui.screens.player

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.content.res.Configuration
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.scaleOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.Send
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.ContentCopy
import androidx.compose.material.icons.rounded.ContentPaste
import androidx.compose.material.icons.rounded.Groups
import androidx.compose.material.icons.rounded.Lock
import androidx.compose.material.icons.rounded.LockOpen
import androidx.compose.material.icons.rounded.Person
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material.icons.rounded.Share
import androidx.compose.material.icons.rounded.Sync
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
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
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.TextRange
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.text.input.TextFieldValue
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.kyant.backdrop.backdrops.LayerBackdrop
import com.oam.zenithmovies.core.haptics.ZenithHaptics
import com.oam.zenithmovies.ui.common.LiquidGlassIconButton
import com.oam.zenithmovies.ui.common.LiquidGlassModalOverlay
import com.oam.zenithmovies.ui.common.LiquidGlassPillButton
import com.oam.zenithmovies.ui.common.ZenithToastManager
import com.oam.zenithmovies.ui.theme.ZenithTheme
import com.oam.zenithmovies.watchtogether.WatchTogetherConnectionStatus
import com.oam.zenithmovies.watchtogether.WatchTogetherManager
import com.oam.zenithmovies.watchtogether.WatchTogetherMediaPayload
import com.oam.zenithmovies.watchtogether.WatchTogetherRole
import com.oam.zenithmovies.watchtogether.WatchTogetherRoomCodec
import com.oam.zenithmovies.watchtogether.WatchTogetherRoomUiState
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlin.math.roundToInt

private val ReactionOptions = listOf("🔥", "😂", "😮", "😱", "❤️", "👏", "👍")

internal fun launchWatchTogetherPlayerActivity(
    context: Context,
    media: WatchTogetherMediaPayload,
    startPositionMs: Long,
    startInLandscape: Boolean = false
) {
    val lockedProvider = media.lockedProviderId?.takeIf { it.isNotBlank() }
    val vegaLink = media.vegaStreamLink?.takeIf { it.isNotBlank() }
    if (lockedProvider != null && vegaLink != null) {
        PlayerActivity.launchProviderOnly(
            context = context,
            providerId = lockedProvider,
            streamLink = vegaLink,
            streamType = media.vegaStreamType,
            title = media.title,
            cleanTitle = media.cleanTitle,
            isTv = media.isTv,
            season = media.season,
            episode = media.episode,
            episodeTitle = media.episodeTitle,
            posterUrl = media.posterUrl,
            backdropUrl = media.backdropUrl ?: media.posterUrl,
            tmdbId = media.tmdbId,
            postLink = media.providerPostLink,
            totalEpisodes = media.totalEpisodes,
            startPositionMs = startPositionMs,
            startInLandscape = startInLandscape
        )
    } else {
        PlayerActivity.launch(
            context = context,
            tmdbId = media.tmdbId,
            title = media.title,
            isTv = media.isTv,
            season = media.season,
            episode = media.episode,
            startPositionMs = startPositionMs,
            posterUrl = media.posterUrl,
            backdropUrl = media.backdropUrl ?: media.posterUrl,
            episodeTitle = media.episodeTitle,
            totalEpisodes = media.totalEpisodes,
            imdbId = media.imdbId,
            releaseYear = media.releaseYear,
            cleanTitle = media.cleanTitle,
            startInLandscape = startInLandscape
        )
    }
}

internal fun copyRoomCodeToClipboard(context: Context, displayCode: String) {
    val cm = context.getSystemService(Context.CLIPBOARD_SERVICE) as? ClipboardManager
    cm?.setPrimaryClip(ClipData.newPlainText("Zenith Watch Together Code", displayCode))
    ZenithToastManager.show(context, "Copied room code $displayCode")
}

internal fun shareWatchTogetherInvite(context: Context, state: WatchTogetherRoomUiState) {
    val media = state.media ?: return
    val text = WatchTogetherRoomCodec.buildShareInviteText(
        roomCode = state.roomCode,
        title = media.cleanTitle.ifBlank { media.title },
        season = if (media.isTv) media.season else null,
        episode = if (media.isTv) media.episode else null
    )
    val sendIntent = Intent(Intent.ACTION_SEND).apply {
        type = "text/plain"
        putExtra(Intent.EXTRA_SUBJECT, "Watch ${media.cleanTitle} on Zenith Movies")
        putExtra(Intent.EXTRA_TEXT, text)
    }
    runCatching {
        context.startActivity(Intent.createChooser(sendIntent, "Invite a friend to Watch Together"))
    }.onFailure {
        copyRoomCodeToClipboard(context, state.displayCode)
    }
}

/**
 * Home / Global entry dialog allowing a friend to join an existing Watch Together room
 * by entering or pasting a 6-character code or invite link, or resume an active room.
 */
@Composable
fun WatchTogetherEntryDialog(
    initialCode: String = "",
    backdrop: LayerBackdrop?,
    onRoomJoined: (WatchTogetherMediaPayload) -> Unit,
    onDismiss: () -> Unit
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val wtManager = remember(context) { WatchTogetherManager.getInstance(context) }
    val roomState by wtManager.uiState.collectAsState()
    val zenithColors = ZenithTheme.colors

    var codeInput by remember(initialCode) { mutableStateOf(initialCode) }
    var displayName by remember { mutableStateOf(roomState.localDisplayName) }
    var isJoining by remember { mutableStateOf(false) }
    var joinError by remember { mutableStateOf<String?>(null) }

    fun triggerJoin(targetInput: String = codeInput) {
        if (isJoining) return
        val parsed = WatchTogetherRoomCodec.parseRoomInput(targetInput)
        if (parsed == null) {
            joinError = "Enter a valid 6-character code (e.g. E7K-49M) or paste your friend's invite."
            return
        }
        ZenithHaptics.click(context)
        wtManager.setLocalDisplayName(displayName)
        isJoining = true
        joinError = null
        scope.launch {
            val result = wtManager.joinRoom(parsed.normalizedCode)
            isJoining = false
            result.onSuccess { media ->
                ZenithToastManager.show(context, "Joined room ${parsed.displayCode}!")
                onDismiss()
                onRoomJoined(media)
            }.onFailure { err ->
                joinError = err.message ?: "Could not join room ${parsed.displayCode}"
            }
        }
    }

    LaunchedEffect(initialCode) {
        if (initialCode.isNotBlank() && WatchTogetherRoomCodec.parseRoomInput(initialCode) != null) {
            triggerJoin(initialCode)
        }
    }

    val isDark = zenithColors.isDark
    val modalTextPrimary = if (isDark) Color.White else zenithColors.textPrimary
    val modalTextSecondary = if (isDark) Color(0xFFA8A8BD) else zenithColors.textSecondary
    val fieldBg = if (isDark) Color.White.copy(alpha = 0.08f) else zenithColors.surfaceVariant
    val fieldBorder = if (isDark) Color.White.copy(alpha = 0.16f) else zenithColors.cardBorder

    LiquidGlassModalOverlay(
        backdrop = backdrop,
        onDismiss = { if (!isJoining) onDismiss() },
        cardModifier = Modifier
            .fillMaxWidth(0.92f)
            .widthIn(max = 460.dp)
            .heightIn(max = 560.dp)
    ) { innerBackdrop ->
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 20.dp, vertical = 18.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    Box(
                        modifier = Modifier
                            .size(38.dp)
                            .clip(CircleShape)
                            .background(zenithColors.accent.copy(alpha = 0.18f)),
                        contentAlignment = Alignment.Center
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.Groups,
                            contentDescription = null,
                            tint = zenithColors.accent,
                            modifier = Modifier.size(21.dp)
                        )
                    }
                    Column {
                        Text(
                            text = "Watch Together",
                            color = modalTextPrimary,
                            fontSize = 18.sp,
                            fontWeight = FontWeight.Bold
                        )
                        Text(
                            text = "Android-to-Android Live Sync",
                            color = modalTextSecondary,
                            fontSize = 12.sp
                        )
                    }
                }

                LiquidGlassIconButton(
                    icon = Icons.Rounded.Close,
                    contentDescription = "Close",
                    backdrop = innerBackdrop,
                    onClick = { if (!isJoining) onDismiss() },
                    size = 34.dp,
                    iconSize = 18.dp
                )
            }

            if (roomState.isActive && roomState.media != null && !isJoining) {
                val activeMedia = roomState.media!!
                Surface(
                    shape = RoundedCornerShape(16.dp),
                    color = zenithColors.accent.copy(alpha = 0.14f),
                    border = BorderStroke(1.dp, zenithColors.accent.copy(alpha = 0.40f))
                ) {
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(14.dp),
                        verticalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Text(
                                text = "Active Room • ${roomState.displayCode}",
                                color = zenithColors.accent,
                                fontSize = 13.sp,
                                fontWeight = FontWeight.Bold
                            )
                            Text(
                                text = "${roomState.participantCount} watching",
                                color = modalTextSecondary,
                                fontSize = 12.sp
                            )
                        }
                        Text(
                            text = activeMedia.cleanTitle.ifBlank { activeMedia.title },
                            color = modalTextPrimary,
                            fontSize = 15.sp,
                            fontWeight = FontWeight.SemiBold,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            LiquidGlassPillButton(
                                backdrop = innerBackdrop,
                                onClick = {
                                    ZenithHaptics.click(context)
                                    onDismiss()
                                    onRoomJoined(activeMedia)
                                },
                                isPrimaryGlass = true,
                                shape = RoundedCornerShape(14.dp),
                                contentPadding = PaddingValues(horizontal = 12.dp, vertical = 9.dp),
                                modifier = Modifier.weight(1f)
                            ) {
                                Icon(
                                    imageVector = Icons.Rounded.PlayArrow,
                                    contentDescription = null,
                                    tint = Color.White,
                                    modifier = Modifier.size(18.dp)
                                )
                                Spacer(modifier = Modifier.width(4.dp))
                                Text(
                                    text = "Open Player",
                                    color = Color.White,
                                    fontSize = 13.sp,
                                    fontWeight = FontWeight.Bold
                                )
                            }
                            LiquidGlassPillButton(
                                backdrop = innerBackdrop,
                                onClick = {
                                    ZenithHaptics.tick(context)
                                    wtManager.leaveRoom()
                                    ZenithToastManager.show(context, "Ended Watch Together room")
                                },
                                isPrimaryGlass = false,
                                shape = RoundedCornerShape(14.dp),
                                contentPadding = PaddingValues(horizontal = 14.dp, vertical = 9.dp)
                            ) {
                                Text(
                                    text = "End Party",
                                    color = modalTextPrimary,
                                    fontSize = 13.sp,
                                    fontWeight = FontWeight.Medium
                                )
                            }
                        }
                    }
                }
            }

            Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                Text(
                    text = "Your Name",
                    color = modalTextSecondary,
                    fontSize = 12.sp,
                    fontWeight = FontWeight.SemiBold
                )
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(14.dp))
                        .background(fieldBg)
                        .border(1.dp, fieldBorder, RoundedCornerShape(14.dp))
                        .padding(horizontal = 14.dp, vertical = 11.dp)
                ) {
                    if (displayName.isBlank()) {
                        Text(
                            text = "Enter your nickname",
                            color = modalTextSecondary.copy(alpha = 0.65f),
                            fontSize = 14.sp
                        )
                    }
                    BasicTextField(
                        value = displayName,
                        onValueChange = { displayName = it.take(24) },
                        singleLine = true,
                        textStyle = TextStyle(
                            color = modalTextPrimary,
                            fontSize = 14.sp,
                            fontWeight = FontWeight.Medium
                        ),
                        cursorBrush = SolidColor(zenithColors.accent),
                        modifier = Modifier.fillMaxWidth()
                    )
                }
            }

            Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(
                        text = "Enter Friend's Room Code",
                        color = modalTextSecondary,
                        fontSize = 12.sp,
                        fontWeight = FontWeight.SemiBold
                    )
                    Row(
                        modifier = Modifier
                            .clip(RoundedCornerShape(10.dp))
                            .clickable {
                                val cm = context.getSystemService(Context.CLIPBOARD_SERVICE) as? ClipboardManager
                                val pasted = cm?.primaryClip?.getItemAt(0)?.coerceToText(context)?.toString().orEmpty()
                                val parsed = WatchTogetherRoomCodec.parseRoomInput(pasted)
                                if (parsed != null) {
                                    codeInput = parsed.displayCode
                                    joinError = null
                                } else if (pasted.isNotBlank()) {
                                    codeInput = pasted.trim().take(20)
                                }
                            }
                            .padding(horizontal = 6.dp, vertical = 2.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(4.dp)
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.ContentPaste,
                            contentDescription = "Paste",
                            tint = zenithColors.accent,
                            modifier = Modifier.size(14.dp)
                        )
                        Text(
                            text = "Paste",
                            color = zenithColors.accent,
                            fontSize = 12.sp,
                            fontWeight = FontWeight.SemiBold
                        )
                    }
                }

                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(14.dp))
                        .background(fieldBg)
                        .border(1.dp, fieldBorder, RoundedCornerShape(14.dp))
                        .padding(horizontal = 14.dp, vertical = 12.dp)
                ) {
                    if (codeInput.isEmpty()) {
                        Text(
                            text = "e.g. E7K-49M",
                            color = modalTextSecondary.copy(alpha = 0.6f),
                            fontSize = 15.sp,
                            fontFamily = FontFamily.Monospace
                        )
                    }
                    BasicTextField(
                        value = codeInput,
                        onValueChange = {
                            codeInput = it
                            joinError = null
                        },
                        singleLine = true,
                        keyboardOptions = KeyboardOptions(
                            capitalization = KeyboardCapitalization.Characters,
                            imeAction = ImeAction.Go
                        ),
                        keyboardActions = KeyboardActions(onGo = { triggerJoin() }),
                        textStyle = TextStyle(
                            color = modalTextPrimary,
                            fontSize = 16.sp,
                            fontWeight = FontWeight.Bold,
                            fontFamily = FontFamily.Monospace,
                            letterSpacing = 1.sp
                        ),
                        cursorBrush = SolidColor(zenithColors.accent),
                        modifier = Modifier.fillMaxWidth()
                    )
                }

                Text(
                    text = "Tip: To host a room, open any Movie or TV Show and tap Watch Together.",
                    color = modalTextSecondary,
                    fontSize = 11.5.sp,
                    lineHeight = 16.sp
                )
            }

            if (!joinError.isNullOrBlank()) {
                Surface(
                    shape = RoundedCornerShape(12.dp),
                    color = Color(0xFFE53935).copy(alpha = 0.16f),
                    border = BorderStroke(1.dp, Color(0xFFE53935).copy(alpha = 0.42f))
                ) {
                    Text(
                        text = joinError.orEmpty(),
                        color = if (isDark) Color(0xFFFF8A80) else Color(0xFFB71C1C),
                        fontSize = 12.sp,
                        lineHeight = 16.sp,
                        modifier = Modifier.padding(10.dp)
                    )
                }
            }

            LiquidGlassPillButton(
                backdrop = innerBackdrop,
                onClick = { triggerJoin() },
                isPrimaryGlass = true,
                shape = RoundedCornerShape(18.dp),
                contentPadding = PaddingValues(vertical = 13.dp),
                modifier = Modifier.fillMaxWidth()
            ) {
                if (isJoining) {
                    CircularProgressIndicator(
                        color = Color.White,
                        strokeWidth = 2.2.dp,
                        modifier = Modifier.size(18.dp)
                    )
                    Spacer(modifier = Modifier.width(8.dp))
                    Text(
                        text = roomState.statusDetail ?: "Connecting...",
                        color = Color.White,
                        fontSize = 14.sp,
                        fontWeight = FontWeight.Bold,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                } else {
                    Text(
                        text = "Join Watch Party",
                        color = Color.White,
                        fontSize = 15.sp,
                        fontWeight = FontWeight.Bold
                    )
                }
            }
        }
    }
}

/**
 * Dialog opened from Movie / TV / Provider Details or inside Player to create and share a room.
 */
@Composable
fun WatchTogetherCreateRoomDialog(
    media: WatchTogetherMediaPayload,
    initialPositionMs: Long = 0L,
    isPlaying: Boolean = false,
    playbackSpeed: Float = 1.0f,
    backdrop: LayerBackdrop?,
    onStartWatchingRoom: (WatchTogetherRoomUiState) -> Unit,
    onDismiss: () -> Unit
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val wtManager = remember(context) { WatchTogetherManager.getInstance(context) }
    val roomState by wtManager.uiState.collectAsState()
    val zenithColors = ZenithTheme.colors

    var displayName by remember { mutableStateOf(roomState.localDisplayName) }
    var hostOnlyControl by remember { mutableStateOf(false) }
    var firewallMode by remember { mutableStateOf(false) }
    var isCreating by remember { mutableStateOf(false) }
    var createError by remember { mutableStateOf<String?>(null) }
    var createdRoomLocally by remember { mutableStateOf(roomState.isActive && roomState.media?.sameTitleAs(media) == true) }

    val isDark = zenithColors.isDark
    val modalTextPrimary = if (isDark) Color.White else zenithColors.textPrimary
    val modalTextSecondary = if (isDark) Color(0xFFA8A8BD) else zenithColors.textSecondary
    val fieldBg = if (isDark) Color.White.copy(alpha = 0.08f) else zenithColors.surfaceVariant
    val fieldBorder = if (isDark) Color.White.copy(alpha = 0.16f) else zenithColors.cardBorder

    LiquidGlassModalOverlay(
        backdrop = backdrop,
        onDismiss = { if (!isCreating) onDismiss() },
        cardModifier = playerOptionDialogCardModifier()
    ) { innerBackdrop ->
        Column(
            modifier = Modifier
                .fillMaxSize()
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 18.dp, vertical = 14.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                    modifier = Modifier.weight(1f)
                ) {
                    Box(
                        modifier = Modifier
                            .size(36.dp)
                            .clip(CircleShape)
                            .background(zenithColors.accent.copy(alpha = 0.18f)),
                        contentAlignment = Alignment.Center
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.Groups,
                            contentDescription = null,
                            tint = zenithColors.accent,
                            modifier = Modifier.size(20.dp)
                        )
                    }
                    Column {
                        Text(
                            text = "Watch Together",
                            color = modalTextPrimary,
                            fontSize = 17.sp,
                            fontWeight = FontWeight.Bold
                        )
                        Text(
                            text = media.title,
                            color = modalTextSecondary,
                            fontSize = 12.sp,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                }

                LiquidGlassIconButton(
                    icon = Icons.Rounded.Close,
                    contentDescription = "Close",
                    backdrop = innerBackdrop,
                    onClick = { if (!isCreating) onDismiss() },
                    size = 34.dp,
                    iconSize = 18.dp
                )
            }

            if (createdRoomLocally && roomState.isActive) {
                Surface(
                    shape = RoundedCornerShape(18.dp),
                    color = zenithColors.accent.copy(alpha = 0.14f),
                    border = BorderStroke(1.dp, zenithColors.accent.copy(alpha = 0.45f))
                ) {
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(16.dp),
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        Text(
                            text = "ROOM READY • SHARE WITH FRIEND",
                            color = zenithColors.accent,
                            fontSize = 11.sp,
                            fontWeight = FontWeight.Bold,
                            letterSpacing = 0.8.sp
                        )
                        Text(
                            text = roomState.displayCode,
                            color = modalTextPrimary,
                            fontSize = 28.sp,
                            fontWeight = FontWeight.ExtraBold,
                            fontFamily = FontFamily.Monospace,
                            letterSpacing = 2.sp
                        )
                        Text(
                            text = "${roomState.participantCount} in room • ${roomState.relay.displayName}",
                            color = modalTextSecondary,
                            fontSize = 12.sp
                        )
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            LiquidGlassPillButton(
                                backdrop = innerBackdrop,
                                onClick = {
                                    ZenithHaptics.click(context)
                                    copyRoomCodeToClipboard(context, roomState.displayCode)
                                },
                                isPrimaryGlass = false,
                                shape = RoundedCornerShape(12.dp),
                                contentPadding = PaddingValues(vertical = 10.dp),
                                modifier = Modifier.weight(1f)
                            ) {
                                Icon(
                                    imageVector = Icons.Rounded.ContentCopy,
                                    contentDescription = null,
                                    tint = modalTextPrimary,
                                    modifier = Modifier.size(16.dp)
                                )
                                Spacer(modifier = Modifier.width(6.dp))
                                Text("Copy Code", color = modalTextPrimary, fontSize = 13.sp, fontWeight = FontWeight.SemiBold)
                            }
                            LiquidGlassPillButton(
                                backdrop = innerBackdrop,
                                onClick = {
                                    ZenithHaptics.click(context)
                                    shareWatchTogetherInvite(context, roomState)
                                },
                                isPrimaryGlass = false,
                                shape = RoundedCornerShape(12.dp),
                                contentPadding = PaddingValues(vertical = 10.dp),
                                modifier = Modifier.weight(1f)
                            ) {
                                Icon(
                                    imageVector = Icons.Rounded.Share,
                                    contentDescription = null,
                                    tint = modalTextPrimary,
                                    modifier = Modifier.size(16.dp)
                                )
                                Spacer(modifier = Modifier.width(6.dp))
                                Text("Share Invite", color = modalTextPrimary, fontSize = 13.sp, fontWeight = FontWeight.SemiBold)
                            }
                        }
                    }
                }

                LiquidGlassPillButton(
                    backdrop = innerBackdrop,
                    onClick = {
                        ZenithHaptics.click(context)
                        onDismiss()
                        onStartWatchingRoom(roomState)
                    },
                    isPrimaryGlass = true,
                    shape = RoundedCornerShape(16.dp),
                    contentPadding = PaddingValues(vertical = 13.dp),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Icon(
                        imageVector = Icons.Rounded.PlayArrow,
                        contentDescription = null,
                        tint = Color.White,
                        modifier = Modifier.size(20.dp)
                    )
                    Spacer(modifier = Modifier.width(6.dp))
                    Text(
                        text = "Start Watching Together",
                        color = Color.White,
                        fontSize = 15.sp,
                        fontWeight = FontWeight.Bold
                    )
                }
            } else {
                Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    Text(
                        text = "Your Name",
                        color = modalTextSecondary,
                        fontSize = 12.sp,
                        fontWeight = FontWeight.SemiBold
                    )
                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(12.dp))
                            .background(fieldBg)
                            .border(1.dp, fieldBorder, RoundedCornerShape(12.dp))
                            .padding(horizontal = 12.dp, vertical = 10.dp)
                    ) {
                        BasicTextField(
                            value = displayName,
                            onValueChange = { displayName = it.take(24) },
                            singleLine = true,
                            textStyle = TextStyle(
                                color = modalTextPrimary,
                                fontSize = 14.sp,
                                fontWeight = FontWeight.Medium
                            ),
                            cursorBrush = SolidColor(zenithColors.accent),
                            modifier = Modifier.fillMaxWidth()
                        )
                    }
                }

                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(12.dp))
                        .background(fieldBg)
                        .padding(horizontal = 12.dp, vertical = 8.dp),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Column(modifier = Modifier.weight(1f).padding(end = 10.dp)) {
                        Text(
                            text = "Only Host Controls Playback",
                            color = modalTextPrimary,
                            fontSize = 13.5.sp,
                            fontWeight = FontWeight.SemiBold
                        )
                        Text(
                            text = "Pause & seek stay locked to you while friends watch.",
                            color = modalTextSecondary,
                            fontSize = 11.sp
                        )
                    }
                    Switch(
                        checked = hostOnlyControl,
                        onCheckedChange = { hostOnlyControl = it },
                        colors = SwitchDefaults.colors(checkedTrackColor = zenithColors.accent)
                    )
                }

                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(12.dp))
                        .background(fieldBg)
                        .padding(horizontal = 12.dp, vertical = 8.dp),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Column(modifier = Modifier.weight(1f).padding(end = 10.dp)) {
                        Text(
                            text = "Firewall Mode (HTTPS Port 443)",
                            color = modalTextPrimary,
                            fontSize = 13.5.sp,
                            fontWeight = FontWeight.SemiBold
                        )
                        Text(
                            text = "Use when school/office Wi-Fi blocks standard sync ports.",
                            color = modalTextSecondary,
                            fontSize = 11.sp
                        )
                    }
                    Switch(
                        checked = firewallMode,
                        onCheckedChange = { firewallMode = it },
                        colors = SwitchDefaults.colors(checkedTrackColor = zenithColors.accent)
                    )
                }

                if (!createError.isNullOrBlank()) {
                    Text(
                        text = createError.orEmpty(),
                        color = if (isDark) Color(0xFFFF8A80) else Color(0xFFB71C1C),
                        fontSize = 12.sp
                    )
                }

                LiquidGlassPillButton(
                    backdrop = innerBackdrop,
                    onClick = {
                        if (isCreating) return@LiquidGlassPillButton
                        ZenithHaptics.click(context)
                        wtManager.setLocalDisplayName(displayName)
                        isCreating = true
                        createError = null
                        scope.launch {
                            val res = wtManager.createRoom(
                                media = media,
                                initialPositionMs = initialPositionMs,
                                isPlaying = isPlaying,
                                playbackSpeed = playbackSpeed,
                                hostOnlyControl = hostOnlyControl,
                                firewallMode = firewallMode
                            )
                            isCreating = false
                            res.onSuccess {
                                createdRoomLocally = true
                            }.onFailure { err ->
                                createError = err.message ?: "Failed to create room"
                            }
                        }
                    },
                    isPrimaryGlass = true,
                    shape = RoundedCornerShape(16.dp),
                    contentPadding = PaddingValues(vertical = 12.dp),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    if (isCreating) {
                        CircularProgressIndicator(
                            color = Color.White,
                            strokeWidth = 2.dp,
                            modifier = Modifier.size(18.dp)
                        )
                        Spacer(modifier = Modifier.width(8.dp))
                        Text("Creating Room...", color = Color.White, fontSize = 14.sp, fontWeight = FontWeight.Bold)
                    } else {
                        Icon(
                            imageVector = Icons.Rounded.Groups,
                            contentDescription = null,
                            tint = Color.White,
                            modifier = Modifier.size(20.dp)
                        )
                        Spacer(modifier = Modifier.width(8.dp))
                        Text(
                            text = "Create Room & Get Code",
                            color = Color.White,
                            fontSize = 15.sp,
                            fontWeight = FontWeight.Bold
                        )
                    }
                }
            }
        }
    }
}

/**
 * In-player Watch Together control center:
 * - Room code + Copy & Share invite
 * - Live peers list
 * - Quick emoji reactions
 * - Live mini chat
 * - Re-sync, Host-Only Lock, and Leave/End actions
 */
@Composable
fun WatchTogetherSheetDialog(
    media: WatchTogetherMediaPayload,
    currentPositionMs: Long,
    isPlaying: Boolean,
    playbackSpeed: Float,
    backdrop: LayerBackdrop?,
    onDismiss: () -> Unit
) {
    val context = LocalContext.current
    val wtManager = remember(context) { WatchTogetherManager.getInstance(context) }
    val roomState by wtManager.uiState.collectAsState()
    val zenithColors = ZenithTheme.colors

    LaunchedEffect(Unit) {
        wtManager.markChatRead()
    }

    if (!roomState.isActive) {
        WatchTogetherCreateRoomDialog(
            media = media,
            initialPositionMs = currentPositionMs,
            isPlaying = isPlaying,
            playbackSpeed = playbackSpeed,
            backdrop = backdrop,
            onStartWatchingRoom = { onDismiss() },
            onDismiss = onDismiss
        )
        return
    }

    val isLandscape = LocalConfiguration.current.orientation == Configuration.ORIENTATION_LANDSCAPE
    val isDark = zenithColors.isDark
    val modalTextPrimary = if (isDark) Color.White else zenithColors.textPrimary
    val modalTextSecondary = if (isDark) Color(0xFFB4B4C8) else zenithColors.textSecondary
    val chatContainerBg = if (isDark) Color(0xFF0E1018).copy(alpha = 0.78f) else zenithColors.surfaceVariant.copy(alpha = 0.92f)
    val fieldBg = if (isDark) Color(0xFF1A1D29).copy(alpha = 0.86f) else zenithColors.surfaceVariant
    val fieldBorder = if (isDark) Color.White.copy(alpha = 0.16f) else zenithColors.cardBorder

    var chatFieldValue by remember { mutableStateOf(TextFieldValue("")) }
    val chatListState = rememberLazyListState()

    fun sendCurrentChatMessage() {
        val trimmed = chatFieldValue.text.trim()
        if (trimmed.isNotEmpty()) {
            ZenithHaptics.tick(context)
            wtManager.sendChatMessage(trimmed)
            chatFieldValue = TextFieldValue("")
        }
    }

    fun appendEmojiToInput(emoji: String) {
        ZenithHaptics.tick(context)
        val currentText = chatFieldValue.text
        val selStart = chatFieldValue.selection.start.coerceIn(0, currentText.length)
        val selEnd = chatFieldValue.selection.end.coerceIn(0, currentText.length)
        val minIdx = minOf(selStart, selEnd)
        val maxIdx = maxOf(selStart, selEnd)
        val updated = (currentText.substring(0, minIdx) + emoji + currentText.substring(maxIdx)).take(240)
        val nextCursor = (minIdx + emoji.length).coerceAtMost(updated.length)
        chatFieldValue = TextFieldValue(text = updated, selection = TextRange(nextCursor))
    }

    LaunchedEffect(roomState.chatMessages.size) {
        if (roomState.chatMessages.isNotEmpty()) {
            chatListState.animateScrollToItem(roomState.chatMessages.lastIndex)
        }
        wtManager.markChatRead()
    }

    val statusDotColor = when (roomState.status) {
        WatchTogetherConnectionStatus.CONNECTED -> Color(0xFF34D399)
        WatchTogetherConnectionStatus.CONNECTING,
        WatchTogetherConnectionStatus.RECONNECTING -> Color(0xFFFBBF24)
        WatchTogetherConnectionStatus.ERROR -> Color(0xFFEF4444)
        WatchTogetherConnectionStatus.IDLE -> Color(0xFF9CA3AF)
    }

    @Composable
    fun ChatPanelContent(
        innerBackdrop: LayerBackdrop,
        showCloseInHeader: Boolean,
        modifier: Modifier = Modifier
    ) {
        Column(
            modifier = modifier,
            verticalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            if (showCloseInHeader) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(
                        text = "Party Chat",
                        color = modalTextPrimary,
                        fontSize = 15.5.sp,
                        fontWeight = FontWeight.Bold
                    )
                    LiquidGlassIconButton(
                        icon = Icons.Rounded.Close,
                        contentDescription = "Close",
                        backdrop = innerBackdrop,
                        onClick = onDismiss,
                        size = 32.dp,
                        iconSize = 17.dp
                    )
                }
            }

            // Priority Chat Log — spacious, crisp contrast, takes full remaining space
            LazyColumn(
                state = chatListState,
                modifier = Modifier
                    .weight(1f)
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(16.dp))
                    .background(chatContainerBg)
                    .border(0.9.dp, fieldBorder, RoundedCornerShape(16.dp))
                    .padding(horizontal = 12.dp, vertical = 10.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                items(roomState.chatMessages, key = { it.id }) { msg ->
                    if (msg.isSystem) {
                        Text(
                            text = msg.text,
                            color = modalTextSecondary,
                            fontSize = 11.5.sp,
                            textAlign = TextAlign.Center,
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(vertical = 2.dp)
                        )
                    } else {
                        val isMine = msg.senderId == roomState.localPeerId
                        Column(
                            horizontalAlignment = if (isMine) Alignment.End else Alignment.Start,
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Text(
                                text = if (isMine) "You" else msg.senderName,
                                color = if (isMine) zenithColors.accent else modalTextSecondary,
                                fontSize = 10.5.sp,
                                fontWeight = FontWeight.SemiBold,
                                modifier = Modifier.padding(horizontal = 4.dp, vertical = 1.dp)
                            )
                            Surface(
                                shape = RoundedCornerShape(14.dp),
                                color = if (isMine) {
                                    zenithColors.accent.copy(alpha = 0.28f)
                                } else if (isDark) {
                                    Color.White.copy(alpha = 0.12f)
                                } else {
                                    Color.White
                                },
                                border = BorderStroke(
                                    0.7.dp,
                                    if (isMine) zenithColors.accent.copy(alpha = 0.45f) else fieldBorder
                                )
                            ) {
                                Text(
                                    text = msg.text,
                                    color = modalTextPrimary,
                                    fontSize = 13.5.sp,
                                    lineHeight = 18.sp,
                                    modifier = Modifier.padding(horizontal = 12.dp, vertical = 7.dp)
                                )
                            }
                        }
                    }
                }
            }

            // Tap-to-Type Emoji Strip (inserts directly into chat input box)
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .horizontalScroll(rememberScrollState()),
                horizontalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                ReactionOptions.forEach { emoji ->
                    Surface(
                        shape = RoundedCornerShape(10.dp),
                        color = fieldBg,
                        border = BorderStroke(0.8.dp, fieldBorder),
                        modifier = Modifier.clickable { appendEmojiToInput(emoji) }
                    ) {
                        Text(
                            text = emoji,
                            fontSize = 16.sp,
                            modifier = Modifier.padding(horizontal = 10.dp, vertical = 4.dp)
                        )
                    }
                }
            }

            // Chat Input + Send
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Box(
                    modifier = Modifier
                        .weight(1f)
                        .clip(RoundedCornerShape(14.dp))
                        .background(fieldBg)
                        .border(0.9.dp, fieldBorder, RoundedCornerShape(14.dp))
                        .padding(horizontal = 12.dp, vertical = 10.dp)
                ) {
                    if (chatFieldValue.text.isEmpty()) {
                        Text(
                            text = "Type a message...",
                            color = modalTextSecondary.copy(alpha = 0.7f),
                            fontSize = 13.5.sp
                        )
                    }
                    BasicTextField(
                        value = chatFieldValue,
                        onValueChange = { next ->
                            chatFieldValue = if (next.text.length <= 240) {
                                next
                            } else {
                                next.copy(text = next.text.take(240))
                            }
                        },
                        singleLine = true,
                        keyboardOptions = KeyboardOptions(imeAction = ImeAction.Send),
                        keyboardActions = KeyboardActions(onSend = { sendCurrentChatMessage() }),
                        textStyle = TextStyle(color = modalTextPrimary, fontSize = 13.5.sp),
                        cursorBrush = SolidColor(zenithColors.accent),
                        modifier = Modifier.fillMaxWidth()
                    )
                }

                LiquidGlassIconButton(
                    icon = Icons.AutoMirrored.Rounded.Send,
                    contentDescription = "Send",
                    backdrop = innerBackdrop,
                    tint = zenithColors.accent,
                    onClick = { sendCurrentChatMessage() },
                    size = 40.dp,
                    iconSize = 18.dp
                )
            }
        }
    }

    LiquidGlassModalOverlay(
        backdrop = backdrop,
        onDismiss = onDismiss,
        cardModifier = playerOptionDialogCardModifier()
    ) { innerBackdrop ->
        if (isLandscape) {
            // Clean 2-Column Landscape Layout: Left = Room & Controls, Right = Spacious Priority Chat
            Row(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(horizontal = 16.dp, vertical = 14.dp),
                horizontalArrangement = Arrangement.spacedBy(14.dp)
            ) {
                Column(
                    modifier = Modifier
                        .width(214.dp)
                        .fillMaxHeight(),
                    verticalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(7.dp)
                    ) {
                        Box(
                            modifier = Modifier
                                .size(9.dp)
                                .clip(CircleShape)
                                .background(statusDotColor)
                        )
                        Text(
                            text = roomState.displayCode,
                            color = modalTextPrimary,
                            fontSize = 16.5.sp,
                            fontWeight = FontWeight.ExtraBold,
                            fontFamily = FontFamily.Monospace
                        )
                        Surface(
                            shape = RoundedCornerShape(999.dp),
                            color = zenithColors.accent.copy(alpha = 0.20f)
                        ) {
                            Text(
                                text = "${roomState.participantCount} online",
                                color = zenithColors.accent,
                                fontSize = 10.5.sp,
                                fontWeight = FontWeight.Bold,
                                modifier = Modifier.padding(horizontal = 7.dp, vertical = 2.dp)
                            )
                        }
                    }

                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        LiquidGlassPillButton(
                            backdrop = innerBackdrop,
                            onClick = {
                                ZenithHaptics.tick(context)
                                copyRoomCodeToClipboard(context, roomState.displayCode)
                            },
                            isPrimaryGlass = false,
                            shape = RoundedCornerShape(12.dp),
                            contentPadding = PaddingValues(horizontal = 10.dp, vertical = 7.dp),
                            modifier = Modifier.weight(1f)
                        ) {
                            Icon(Icons.Rounded.ContentCopy, contentDescription = "Copy", tint = modalTextPrimary, modifier = Modifier.size(14.dp))
                            Spacer(modifier = Modifier.width(4.dp))
                            Text("Copy", color = modalTextPrimary, fontSize = 12.sp, fontWeight = FontWeight.SemiBold)
                        }
                        LiquidGlassPillButton(
                            backdrop = innerBackdrop,
                            onClick = {
                                ZenithHaptics.click(context)
                                shareWatchTogetherInvite(context, roomState)
                            },
                            isPrimaryGlass = false,
                            shape = RoundedCornerShape(12.dp),
                            contentPadding = PaddingValues(horizontal = 10.dp, vertical = 7.dp),
                            modifier = Modifier.weight(1f)
                        ) {
                            Icon(Icons.Rounded.Share, contentDescription = "Share", tint = modalTextPrimary, modifier = Modifier.size(14.dp))
                            Spacer(modifier = Modifier.width(4.dp))
                            Text("Share", color = modalTextPrimary, fontSize = 12.sp, fontWeight = FontWeight.SemiBold)
                        }
                    }

                    // Active Participants list
                    Column(
                        modifier = Modifier
                            .weight(1f)
                            .fillMaxWidth()
                            .verticalScroll(rememberScrollState()),
                        verticalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        Text(
                            text = "Watching",
                            color = modalTextSecondary,
                            fontSize = 11.sp,
                            fontWeight = FontWeight.SemiBold
                        )
                        roomState.peers.forEach { peer ->
                            val isSelf = peer.peerId == roomState.localPeerId
                            Surface(
                                shape = RoundedCornerShape(11.dp),
                                color = if (peer.isHost) zenithColors.accent.copy(alpha = 0.16f) else fieldBg,
                                border = BorderStroke(
                                    0.8.dp,
                                    if (peer.isHost) zenithColors.accent.copy(alpha = 0.42f) else fieldBorder
                                ),
                                modifier = Modifier.fillMaxWidth()
                            ) {
                                Row(
                                    modifier = Modifier.padding(horizontal = 10.dp, vertical = 6.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                                ) {
                                    Icon(
                                        imageVector = Icons.Rounded.Person,
                                        contentDescription = null,
                                        tint = if (peer.isHost) zenithColors.accent else modalTextSecondary,
                                        modifier = Modifier.size(14.dp)
                                    )
                                    Text(
                                        text = buildString {
                                            append(peer.displayName)
                                            if (isSelf) append(" (You)")
                                            if (peer.isHost) append(" • Host")
                                        },
                                        color = modalTextPrimary,
                                        fontSize = 12.sp,
                                        fontWeight = if (peer.isHost || isSelf) FontWeight.SemiBold else FontWeight.Normal,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                }
                            }
                        }
                    }

                    // Stacked Left-Panel Controls (Zero button squishing or overlapping)
                    LiquidGlassPillButton(
                        backdrop = innerBackdrop,
                        onClick = {
                            ZenithHaptics.click(context)
                            wtManager.requestResync()
                        },
                        isPrimaryGlass = false,
                        shape = RoundedCornerShape(12.dp),
                        contentPadding = PaddingValues(horizontal = 12.dp, vertical = 8.dp),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Icon(Icons.Rounded.Sync, contentDescription = null, tint = modalTextPrimary, modifier = Modifier.size(15.dp))
                        Spacer(modifier = Modifier.width(6.dp))
                        Text(
                            text = if (roomState.role == WatchTogetherRole.HOST) "Push Sync" else "Re-sync",
                            color = modalTextPrimary,
                            fontSize = 12.5.sp,
                            fontWeight = FontWeight.SemiBold
                        )
                    }

                    if (roomState.role == WatchTogetherRole.HOST) {
                        LiquidGlassPillButton(
                            backdrop = innerBackdrop,
                            onClick = {
                                ZenithHaptics.tick(context)
                                wtManager.setHostOnlyControl(!roomState.hostOnlyControl)
                            },
                            isPrimaryGlass = roomState.hostOnlyControl,
                            shape = RoundedCornerShape(12.dp),
                            contentPadding = PaddingValues(horizontal = 12.dp, vertical = 8.dp),
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Icon(
                                imageVector = if (roomState.hostOnlyControl) Icons.Rounded.Lock else Icons.Rounded.LockOpen,
                                contentDescription = null,
                                tint = if (roomState.hostOnlyControl) Color.White else modalTextPrimary,
                                modifier = Modifier.size(14.dp)
                            )
                            Spacer(modifier = Modifier.width(6.dp))
                            Text(
                                text = if (roomState.hostOnlyControl) "Host-Only Lock" else "Everyone Controls",
                                color = if (roomState.hostOnlyControl) Color.White else modalTextPrimary,
                                fontSize = 12.sp,
                                fontWeight = FontWeight.SemiBold,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                    }

                    LiquidGlassPillButton(
                        backdrop = innerBackdrop,
                        onClick = {
                            ZenithHaptics.click(context)
                            wtManager.leaveRoom()
                            ZenithToastManager.show(context, "Ended Watch Together for everyone")
                            onDismiss()
                        },
                        isPrimaryGlass = false,
                        surfaceTint = Color(0xFFE53935).copy(alpha = 0.24f),
                        fallbackTint = Color(0xFFE53935).copy(alpha = 0.28f),
                        shape = RoundedCornerShape(12.dp),
                        contentPadding = PaddingValues(horizontal = 12.dp, vertical = 8.dp),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Text(
                            text = "End Party",
                            color = if (isDark) Color(0xFFFF8A80) else Color(0xFFC62828),
                            fontSize = 12.5.sp,
                            fontWeight = FontWeight.Bold
                        )
                    }
                }

                // Hairline separator between Sidebar and Priority Chat
                Box(
                    modifier = Modifier
                        .width(1.dp)
                        .fillMaxHeight()
                        .background(fieldBorder)
                )

                ChatPanelContent(
                    innerBackdrop = innerBackdrop,
                    showCloseInHeader = true,
                    modifier = Modifier
                        .weight(1f)
                        .fillMaxHeight()
                )
            }
        } else {
            // Portrait Layout: Compact Top Header + Peer Strip + Priority Full-Height Chat + Bottom Actions
            Column(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(horizontal = 16.dp, vertical = 14.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        modifier = Modifier.weight(1f)
                    ) {
                        Box(
                            modifier = Modifier
                                .size(9.dp)
                                .clip(CircleShape)
                                .background(statusDotColor)
                        )
                        Text(
                            text = roomState.displayCode,
                            color = modalTextPrimary,
                            fontSize = 17.sp,
                            fontWeight = FontWeight.ExtraBold,
                            fontFamily = FontFamily.Monospace
                        )
                        Surface(
                            shape = RoundedCornerShape(999.dp),
                            color = zenithColors.accent.copy(alpha = 0.2f)
                        ) {
                            Text(
                                text = "${roomState.participantCount} online",
                                color = zenithColors.accent,
                                fontSize = 11.sp,
                                fontWeight = FontWeight.Bold,
                                modifier = Modifier.padding(horizontal = 8.dp, vertical = 2.dp)
                            )
                        }
                    }

                    Row(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalAlignment = Alignment.CenterVertically) {
                        LiquidGlassIconButton(
                            icon = Icons.Rounded.ContentCopy,
                            contentDescription = "Copy Code",
                            backdrop = innerBackdrop,
                            onClick = {
                                ZenithHaptics.tick(context)
                                copyRoomCodeToClipboard(context, roomState.displayCode)
                            },
                            size = 32.dp,
                            iconSize = 16.dp
                        )
                        LiquidGlassIconButton(
                            icon = Icons.Rounded.Share,
                            contentDescription = "Share",
                            backdrop = innerBackdrop,
                            onClick = {
                                ZenithHaptics.click(context)
                                shareWatchTogetherInvite(context, roomState)
                            },
                            size = 32.dp,
                            iconSize = 16.dp
                        )
                        LiquidGlassIconButton(
                            icon = Icons.Rounded.Close,
                            contentDescription = "Close",
                            backdrop = innerBackdrop,
                            onClick = onDismiss,
                            size = 32.dp,
                            iconSize = 16.dp
                        )
                    }
                }

                // Active Participants Strip
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .horizontalScroll(rememberScrollState()),
                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    roomState.peers.forEach { peer ->
                        val isSelf = peer.peerId == roomState.localPeerId
                        Surface(
                            shape = RoundedCornerShape(999.dp),
                            color = if (peer.isHost) zenithColors.accent.copy(alpha = 0.16f) else fieldBg,
                            border = BorderStroke(
                                0.8.dp,
                                if (peer.isHost) zenithColors.accent.copy(alpha = 0.45f) else fieldBorder
                            )
                        ) {
                            Row(
                                modifier = Modifier.padding(horizontal = 9.dp, vertical = 4.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(4.dp)
                            ) {
                                Icon(
                                    imageVector = Icons.Rounded.Person,
                                    contentDescription = null,
                                    tint = if (peer.isHost) zenithColors.accent else modalTextSecondary,
                                    modifier = Modifier.size(13.dp)
                                )
                                Text(
                                    text = buildString {
                                        append(peer.displayName)
                                        if (isSelf) append(" (You)")
                                        if (peer.isHost) append(" • Host")
                                    },
                                    color = modalTextPrimary,
                                    fontSize = 11.5.sp,
                                    fontWeight = if (peer.isHost || isSelf) FontWeight.SemiBold else FontWeight.Normal
                                )
                            }
                        }
                    }
                }

                ChatPanelContent(
                    innerBackdrop = innerBackdrop,
                    showCloseInHeader = false,
                    modifier = Modifier
                        .weight(1f)
                        .fillMaxWidth()
                )

                // Bottom Controls Row
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .horizontalScroll(rememberScrollState()),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    LiquidGlassPillButton(
                        backdrop = innerBackdrop,
                        onClick = {
                            ZenithHaptics.click(context)
                            wtManager.requestResync()
                        },
                        isPrimaryGlass = false,
                        shape = RoundedCornerShape(12.dp),
                        contentPadding = PaddingValues(horizontal = 12.dp, vertical = 8.dp)
                    ) {
                        Icon(Icons.Rounded.Sync, contentDescription = null, tint = modalTextPrimary, modifier = Modifier.size(16.dp))
                        Spacer(modifier = Modifier.width(5.dp))
                        Text(
                            text = if (roomState.role == WatchTogetherRole.HOST) "Push Sync" else "Re-sync",
                            color = modalTextPrimary,
                            fontSize = 12.5.sp,
                            fontWeight = FontWeight.SemiBold
                        )
                    }

                    if (roomState.role == WatchTogetherRole.HOST) {
                        LiquidGlassPillButton(
                            backdrop = innerBackdrop,
                            onClick = {
                                ZenithHaptics.tick(context)
                                wtManager.setHostOnlyControl(!roomState.hostOnlyControl)
                            },
                            isPrimaryGlass = roomState.hostOnlyControl,
                            shape = RoundedCornerShape(12.dp),
                            contentPadding = PaddingValues(horizontal = 12.dp, vertical = 8.dp)
                        ) {
                            Icon(
                                imageVector = if (roomState.hostOnlyControl) Icons.Rounded.Lock else Icons.Rounded.LockOpen,
                                contentDescription = null,
                                tint = if (roomState.hostOnlyControl) Color.White else modalTextPrimary,
                                modifier = Modifier.size(15.dp)
                            )
                            Spacer(modifier = Modifier.width(5.dp))
                            Text(
                                text = if (roomState.hostOnlyControl) "Host-Only Lock" else "Everyone Controls",
                                color = if (roomState.hostOnlyControl) Color.White else modalTextPrimary,
                                fontSize = 12.5.sp,
                                fontWeight = FontWeight.SemiBold
                            )
                        }
                    }

                    LiquidGlassPillButton(
                        backdrop = innerBackdrop,
                        onClick = {
                            ZenithHaptics.click(context)
                            wtManager.leaveRoom()
                            ZenithToastManager.show(context, "Ended Watch Together for everyone")
                            onDismiss()
                        },
                        isPrimaryGlass = false,
                        surfaceTint = Color(0xFFE53935).copy(alpha = 0.24f),
                        fallbackTint = Color(0xFFE53935).copy(alpha = 0.28f),
                        shape = RoundedCornerShape(12.dp),
                        contentPadding = PaddingValues(horizontal = 12.dp, vertical = 8.dp)
                    ) {
                        Text(
                            text = "End Party",
                            color = if (isDark) Color(0xFFFF8A80) else Color(0xFFC62828),
                            fontSize = 12.5.sp,
                            fontWeight = FontWeight.Bold
                        )
                    }
                }
            }
        }
    }
}

/**
 * Non-intrusive player overlay showing incoming Watch Together sync notices & emoji reactions.
 */
@Composable
fun BoxScope.WatchTogetherPlayerHudOverlay(
    roomState: WatchTogetherRoomUiState,
    isInlinePortrait: Boolean,
    onOpenSheet: () -> Unit
) {
    if (!roomState.isActive) return

    // Floating reaction animation
    var visibleReaction by remember { mutableStateOf(roomState.latestReaction) }
    val floatProgress = remember { Animatable(0f) }

    LaunchedEffect(roomState.latestReaction?.id) {
        val react = roomState.latestReaction ?: return@LaunchedEffect
        visibleReaction = react
        floatProgress.snapTo(0f)
        floatProgress.animateTo(
            targetValue = 1f,
            animationSpec = tween(durationMillis = 2_100, easing = FastOutSlowInEasing)
        )
        if (visibleReaction?.id == react.id) {
            visibleReaction = null
        }
    }

    val bannerText = roomState.syncBannerText
    AnimatedVisibility(
        visible = !bannerText.isNullOrBlank(),
        enter = fadeIn() + slideInVertically { -it / 2 },
        exit = fadeOut() + slideOutVertically { -it / 2 },
        modifier = Modifier
            .align(Alignment.TopCenter)
            .padding(top = if (isInlinePortrait) 44.dp else 56.dp)
    ) {
        Surface(
            shape = RoundedCornerShape(999.dp),
            color = Color.Black.copy(alpha = 0.72f),
            border = BorderStroke(0.8.dp, Color.White.copy(alpha = 0.22f)),
            modifier = Modifier.clickable { onOpenSheet() }
        ) {
            Row(
                modifier = Modifier.padding(horizontal = 12.dp, vertical = 5.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                Box(
                    modifier = Modifier
                        .size(7.dp)
                        .clip(CircleShape)
                        .background(Color(0xFF34D399))
                )
                Text(
                    text = bannerText.orEmpty(),
                    color = Color.White,
                    fontSize = 11.5.sp,
                    fontWeight = FontWeight.SemiBold,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }
        }
    }

    val activeReact = visibleReaction
    if (activeReact != null) {
        val p = floatProgress.value
        val yOffset = (-p * if (isInlinePortrait) 64f else 110f).roundToInt()
        val alphaVal = when {
            p < 0.15f -> p / 0.15f
            p > 0.75f -> ((1f - p) / 0.25f).coerceIn(0f, 1f)
            else -> 1f
        }
        Surface(
            shape = RoundedCornerShape(999.dp),
            color = Color.Black.copy(alpha = 0.62f),
            border = BorderStroke(0.8.dp, Color.White.copy(alpha = 0.18f)),
            modifier = Modifier
                .align(Alignment.BottomEnd)
                .padding(end = if (isInlinePortrait) 14.dp else 28.dp, bottom = if (isInlinePortrait) 54.dp else 88.dp)
                .offset { IntOffset(0, yOffset) }
                .alpha(alphaVal)
        ) {
            Row(
                modifier = Modifier.padding(horizontal = 10.dp, vertical = 5.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                Text(text = activeReact.emoji, fontSize = if (isInlinePortrait) 18.sp else 22.sp)
                Text(
                    text = activeReact.senderName,
                    color = Color.White,
                    fontSize = 11.sp,
                    fontWeight = FontWeight.SemiBold
                )
            }
        }
    }
}
