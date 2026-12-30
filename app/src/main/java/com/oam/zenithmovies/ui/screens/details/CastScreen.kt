package com.oam.zenithmovies.ui.screens.details

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.asPaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBars
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Person
import androidx.compose.material3.Icon
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import com.kyant.backdrop.backdrops.layerBackdrop
import com.kyant.backdrop.backdrops.rememberLayerBackdrop
import com.oam.zenithmovies.ui.common.LiquidGlassIconButton
import compose.icons.TablerIcons
import compose.icons.tablericons.ArrowLeft
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import coil.compose.AsyncImage
import androidx.compose.ui.platform.LocalContext
import com.oam.zenithmovies.core.haptics.ZenithHaptics
import com.oam.zenithmovies.ui.screens.main.floatingBottomBarClearance
import com.oam.zenithmovies.data.api.CastMemberDto
import com.oam.zenithmovies.ui.theme.ZenithTheme

@Composable
fun CastScreen(
    contentTitle: String,
    cast: List<CastMemberDto>,
    onBackClick: () -> Unit,
    onActorClick: ((CastMemberDto) -> Unit)? = null
) {
    val context = LocalContext.current
    val castBackdrop = rememberLayerBackdrop()
    val statusBarTop = WindowInsets.statusBars.asPaddingValues().calculateTopPadding()

    val zenithColors = ZenithTheme.colors
    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(zenithColors.background)
    ) {
        if (cast.isEmpty()) {
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .layerBackdrop(castBackdrop)
                    .padding(top = statusBarTop + 72.dp, bottom = floatingBottomBarClearance()),
                contentAlignment = Alignment.Center
            ) {
                Text(
                    text = "No cast information available.",
                    color = zenithColors.textSecondary,
                    fontSize = 14.sp
                )
            }
        } else {
            LazyColumn(
                modifier = Modifier
                    .fillMaxSize()
                    .layerBackdrop(castBackdrop),
                contentPadding = PaddingValues(
                    start = 16.dp,
                    end = 16.dp,
                    top = statusBarTop + 76.dp,
                    bottom = floatingBottomBarClearance()
                ),
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                itemsIndexed(cast, key = { idx, item -> "${item.id}_$idx" }) { index, member ->
                    CastMemberRowItem(
                        member = member,
                        rank = index + 1,
                        onClick = onActorClick?.let { cb ->
                            {
                                ZenithHaptics.click(context)
                                cb(member)
                            }
                        }
                    )
                }
            }
        }

        // Top App Bar with Floating Circular Liquid Glass Back Button
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .align(Alignment.TopCenter)
                .background(
                    Brush.verticalGradient(
                        colors = listOf(
                            zenithColors.headerScrim.copy(alpha = 0.88f),
                            zenithColors.headerScrim.copy(alpha = 0.56f),
                            Color.Transparent
                        )
                    )
                )
                .statusBarsPadding()
        ) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 12.dp, vertical = 10.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                LiquidGlassIconButton(
                    icon = TablerIcons.ArrowLeft,
                    contentDescription = "Back",
                    backdrop = castBackdrop,
                    onClick = {
                        ZenithHaptics.tick(context, isNav = true)
                        onBackClick()
                    },
                    size = 42.dp,
                    iconSize = 22.dp
                )

                Spacer(modifier = Modifier.width(12.dp))

                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = "Cast",
                        color = zenithColors.textPrimary,
                        fontSize = 20.sp,
                        fontWeight = FontWeight.Bold
                    )
                    Text(
                        text = "$contentTitle • ${cast.size} Cast Members",
                        color = zenithColors.textSecondary,
                        fontSize = 12.5.sp,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
            }
        }
    }
}

@Composable
private fun CastMemberRowItem(
    member: CastMemberDto,
    rank: Int,
    onClick: (() -> Unit)? = null
) {
    val zenithColors = ZenithTheme.colors
    Surface(
        color = zenithColors.surface,
        shape = RoundedCornerShape(14.dp),
        border = androidx.compose.foundation.BorderStroke(1.dp, zenithColors.cardBorder),
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(14.dp))
            .then(if (onClick != null) Modifier.clickable(onClick = onClick) else Modifier)
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 14.dp, vertical = 12.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Box(
                modifier = Modifier
                    .size(62.dp)
                    .clip(CircleShape)
                    .background(zenithColors.surfaceElevated)
                    .border(1.dp, zenithColors.cardBorder, CircleShape),
                contentAlignment = Alignment.Center
            ) {
                if (!member.fullProfileUrl.isNullOrBlank()) {
                    AsyncImage(
                        model = member.fullProfileUrl,
                        contentDescription = member.name,
                        contentScale = ContentScale.Crop,
                        modifier = Modifier.fillMaxSize()
                    )
                } else {
                    Icon(
                        imageVector = Icons.Default.Person,
                        contentDescription = member.name,
                        tint = zenithColors.textSecondary,
                        modifier = Modifier.size(30.dp)
                    )
                }
            }

            Spacer(modifier = Modifier.width(14.dp))

            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = member.name,
                    color = zenithColors.textPrimary,
                    fontSize = 15.5.sp,
                    fontWeight = FontWeight.Bold,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )

                Spacer(modifier = Modifier.height(3.dp))

                Text(
                    text = if (!member.character.isNullOrBlank()) {
                        "as ${member.character}"
                    } else {
                        member.knownForDepartment ?: "Actor"
                    },
                    color = zenithColors.textSecondary,
                    fontSize = 13.sp,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis
                )
            }

            Surface(
                color = zenithColors.surfaceElevated,
                shape = RoundedCornerShape(6.dp)
            ) {
                Text(
                    text = "#$rank",
                    color = zenithColors.textSecondary,
                    fontSize = 11.sp,
                    fontWeight = FontWeight.SemiBold,
                    modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp)
                )
            }
        }
    }
}
