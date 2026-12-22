package com.example.loglife.ui.share

import android.graphics.Bitmap
import android.net.Uri
import android.widget.Toast
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.outlined.AddPhotoAlternate
import androidx.compose.material.icons.outlined.Download
import androidx.compose.material.icons.outlined.Share
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Text
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.loglife.data.dao.EventInstanceWithType
import com.example.loglife.ui.theme.HomeAccent
import com.example.loglife.ui.theme.HomeBackground
import com.example.loglife.ui.theme.HomeInk
import com.example.loglife.ui.theme.HomeInkSecondary
import com.example.loglife.ui.theme.HomeSurface
import com.example.loglife.ui.theme.SheetDivider
import com.example.loglife.ui.theme.SheetMuted
import com.example.loglife.ui.theme.sheetMono
import com.example.loglife.ui.theme.sheetText
import com.example.loglife.util.formatClock
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.time.LocalDate

/**
 * Interactive bottom sheet to preview your day's 9:16 Split Timeline + Photo Strip
 * Story, attach photos to specific logged activities, toggle Dark / Paper and
 * privacy, and share straight to Instagram Stories or save as PNG.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ShareDaySheet(
    date: LocalDate,
    logs: List<EventInstanceWithType>,
    onDismiss: () -> Unit,
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()

    var theme by remember { mutableStateOf(StoryTheme.DARK) }
    var hideMoney by remember { mutableStateOf(true) }
    var photosByLogId by remember { mutableStateOf<Map<Long, Uri>>(emptyMap()) }
    var pickingForLogId by remember { mutableStateOf<Long?>(null) }
    var previewBitmap by remember { mutableStateOf<Bitmap?>(null) }
    var busy by remember { mutableStateOf(false) }

    val model = remember(date, logs, photosByLogId, hideMoney, theme) {
        buildDayStoryModel(
            date = date,
            logs = logs,
            photosByLogId = photosByLogId,
            hideMoney = hideMoney,
            theme = theme,
        )
    }

    LaunchedEffect(model) {
        val rendered = withContext(Dispatchers.Default) {
            DayStoryRenderer.render(context, model)
        }
        previewBitmap = rendered
    }

    val photoPicker = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.PickVisualMedia()
    ) { uri ->
        val targetId = pickingForLogId
        pickingForLogId = null
        if (targetId != null && uri != null) {
            photosByLogId = photosByLogId + (targetId to uri)
        }
    }

    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true),
        containerColor = HomeBackground,
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 16.dp)
                .navigationBarsPadding()
                .padding(bottom = 20.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp),
        ) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text("Share your day", style = sheetText(22.sp, FontWeight.Bold), modifier = Modifier.weight(1f))
                // Theme toggle pills
                Row(
                    modifier = Modifier
                        .clip(RoundedCornerShape(12.dp))
                        .background(SheetMuted)
                        .padding(3.dp),
                    horizontalArrangement = Arrangement.spacedBy(3.dp),
                ) {
                    StoryTheme.entries.forEach { option ->
                        val active = option == theme
                        Box(
                            modifier = Modifier
                                .clip(RoundedCornerShape(9.dp))
                                .background(if (active) HomeSurface else Color.Transparent)
                                .clickable { theme = option }
                                .padding(horizontal = 10.dp, vertical = 5.dp),
                        ) {
                            Text(
                                if (option == StoryTheme.DARK) "Dark" else "Paper",
                                style = sheetText(12.sp, FontWeight.SemiBold, if (active) HomeInk else HomeInkSecondary),
                            )
                        }
                    }
                }
            }

            // Live 9:16 preview
            Box(
                modifier = Modifier.fillMaxWidth(),
                contentAlignment = Alignment.Center,
            ) {
                val bmp = previewBitmap
                Box(
                    modifier = Modifier
                        .fillMaxWidth(0.66f)
                        .aspectRatio(9f / 16f)
                        .shadow(16.dp, RoundedCornerShape(20.dp))
                        .clip(RoundedCornerShape(20.dp))
                        .background(if (theme == StoryTheme.DARK) Color(0xFF0F1115) else Color(0xFFF5F3ED)),
                    contentAlignment = Alignment.Center,
                ) {
                    if (bmp != null) {
                        Image(
                            bitmap = bmp.asImageBitmap(),
                            contentDescription = "Day story preview",
                            contentScale = ContentScale.Crop,
                            modifier = Modifier.fillMaxWidth(),
                        )
                    } else {
                        Text("Rendering…", style = sheetMono(12.sp, color = HomeInkSecondary))
                    }
                }
            }

            // Attach photos to specific activities
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(
                        "Attach photos to activities",
                        style = sheetText(14.sp, FontWeight.SemiBold, HomeInk),
                        modifier = Modifier.weight(1f),
                    )
                    Text(
                        "${photosByLogId.size} / ${DayStoryModel.MAX_STORY_PHOTOS}",
                        style = sheetMono(12.sp, color = HomeInkSecondary),
                    )
                }

                if (model.entries.isEmpty()) {
                    Text(
                        "Log an activity first to attach photos.",
                        style = sheetText(13.sp, color = HomeInkSecondary),
                    )
                } else {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .horizontalScroll(rememberScrollState()),
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        model.entries.forEach { entry ->
                            val hasPhoto = entry.photoUri != null
                            val canAdd = hasPhoto || photosByLogId.size < DayStoryModel.MAX_STORY_PHOTOS
                            ActivityPhotoChip(
                                entry = entry,
                                hasPhoto = hasPhoto,
                                enabled = canAdd,
                                onPick = {
                                    pickingForLogId = entry.instanceId
                                    photoPicker.launch(
                                        PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly)
                                    )
                                },
                                onRemove = {
                                    photosByLogId = photosByLogId - entry.instanceId
                                },
                            )
                        }
                    }
                }
            }

            // Hide money privacy chip
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween,
            ) {
                Text("Hide Money In / Out logs", style = sheetText(13.sp, color = HomeInkSecondary))
                Box(
                    modifier = Modifier
                        .clip(RoundedCornerShape(999.dp))
                        .background(if (hideMoney) HomeInk else SheetMuted)
                        .clickable { hideMoney = !hideMoney }
                        .padding(horizontal = 12.dp, vertical = 5.dp),
                ) {
                    Text(
                        if (hideMoney) "Hidden" else "Shown",
                        style = sheetMono(12.sp, FontWeight.SemiBold, if (hideMoney) HomeBackground else HomeInkSecondary),
                    )
                }
            }

            // Action buttons
            val currentBmp = previewBitmap
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(54.dp)
                    .clip(RoundedCornerShape(16.dp))
                    .background(if (currentBmp != null && !busy) HomeAccent else SheetMuted)
                    .clickable(enabled = currentBmp != null && !busy) {
                        val bmp = currentBmp ?: return@clickable
                        busy = true
                        scope.launch {
                            try {
                                withContext(Dispatchers.IO) {
                                    DayStoryRenderer.shareToInstagramStory(context, bmp, date)
                                }
                            } finally {
                                busy = false
                            }
                        }
                    },
                contentAlignment = Alignment.Center,
            ) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Icon(Icons.Outlined.Share, contentDescription = null, tint = Color.White, modifier = Modifier.size(18.dp))
                    Spacer(Modifier.width(8.dp))
                    Text("Share to Instagram Story", style = sheetText(16.sp, FontWeight.SemiBold, Color.White))
                }
            }

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                SecondaryShareButton(
                    label = "Share",
                    icon = Icons.Outlined.Share,
                    enabled = currentBmp != null && !busy,
                    modifier = Modifier.weight(1f),
                    onClick = {
                        val bmp = currentBmp ?: return@SecondaryShareButton
                        busy = true
                        scope.launch {
                            try {
                                withContext(Dispatchers.IO) {
                                    DayStoryRenderer.shareGeneric(context, bmp, date)
                                }
                            } finally {
                                busy = false
                            }
                        }
                    },
                )
                SecondaryShareButton(
                    label = "Save PNG",
                    icon = Icons.Outlined.Download,
                    enabled = currentBmp != null && !busy,
                    modifier = Modifier.weight(1f),
                    onClick = {
                        val bmp = currentBmp ?: return@SecondaryShareButton
                        busy = true
                        scope.launch {
                            val ok = try {
                                withContext(Dispatchers.IO) {
                                    DayStoryRenderer.saveToGallery(context, bmp, date)
                                }
                            } finally {
                                busy = false
                            }
                            Toast.makeText(
                                context,
                                if (ok) "Saved to Pictures/log.life" else "Couldn't save image",
                                Toast.LENGTH_SHORT,
                            ).show()
                        }
                    },
                )
            }
        }
    }
}

@Composable
private fun ActivityPhotoChip(
    entry: StoryLogEntry,
    hasPhoto: Boolean,
    enabled: Boolean,
    onPick: () -> Unit,
    onRemove: () -> Unit,
) {
    Row(
        modifier = Modifier
            .clip(RoundedCornerShape(12.dp))
            .background(if (hasPhoto) HomeInk else HomeSurface)
            .border(1.dp, if (hasPhoto) HomeInk else SheetDivider, RoundedCornerShape(12.dp))
            .clickable(enabled = enabled, onClick = onPick)
            .padding(start = 10.dp, end = if (hasPhoto) 6.dp else 10.dp, top = 7.dp, bottom = 7.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        if (!hasPhoto) {
            Icon(
                Icons.Outlined.AddPhotoAlternate,
                contentDescription = null,
                tint = if (enabled) HomeInkSecondary else HomeInkSecondary.copy(alpha = 0.4f),
                modifier = Modifier.size(15.dp),
            )
            Spacer(Modifier.width(5.dp))
        }
        val title = if (entry.emoji != null) "${entry.emoji} ${entry.name}" else entry.name
        Text(
            text = "${formatClock(entry.startTime)} $title",
            style = sheetText(
                12.sp,
                FontWeight.Medium,
                when {
                    hasPhoto -> HomeBackground
                    enabled -> HomeInk
                    else -> HomeInkSecondary
                },
            ),
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
        if (hasPhoto) {
            Spacer(Modifier.width(6.dp))
            Box(
                modifier = Modifier
                    .size(20.dp)
                    .clip(CircleShape)
                    .background(HomeBackground.copy(alpha = 0.2f))
                    .clickable(onClick = onRemove),
                contentAlignment = Alignment.Center,
            ) {
                Icon(Icons.Filled.Close, contentDescription = "Remove photo", tint = HomeBackground, modifier = Modifier.size(12.dp))
            }
        }
    }
}

@Composable
private fun SecondaryShareButton(
    label: String,
    icon: androidx.compose.ui.graphics.vector.ImageVector,
    enabled: Boolean,
    modifier: Modifier = Modifier,
    onClick: () -> Unit,
) {
    Row(
        modifier = modifier
            .height(46.dp)
            .clip(RoundedCornerShape(14.dp))
            .background(HomeSurface)
            .clickable(enabled = enabled, onClick = onClick)
            .padding(horizontal = 12.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.Center,
    ) {
        Icon(icon, contentDescription = null, tint = HomeInk, modifier = Modifier.size(17.dp))
        Spacer(Modifier.width(6.dp))
        Text(label, style = sheetText(14.sp, FontWeight.SemiBold, HomeInk))
    }
}
