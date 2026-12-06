package com.example.ui.screens

import android.Manifest
import android.os.Build
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Image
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
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.InsertDriveFile
import androidx.compose.material.icons.rounded.Bolt
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.FolderOpen
import androidx.compose.material.icons.rounded.Nfc
import androidx.compose.material.icons.rounded.PhotoLibrary
import androidx.compose.material.icons.rounded.Stop
import androidx.compose.material.icons.rounded.Videocam
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import coil.compose.AsyncImage
import com.example.R
import com.example.model.MediaKind
import com.example.model.NfcHardwareStatus
import com.example.model.SelectedMediaItem
import com.example.model.ShareMode
import com.example.model.TransferProgressState
import com.example.ui.components.AnimatedNfcRadar
import com.example.ui.components.NfcStatusBanner
import com.example.ui.components.TransferProgressCard
import com.example.viewmodel.NfcShareViewModel

@Composable
fun SendScreen(
    hardwareStatus: NfcHardwareStatus,
    selectedItems: List<SelectedMediaItem>,
    textMessage: String,
    shareMode: ShareMode,
    senderState: TransferProgressState,
    onAddUris: (List<android.net.Uri>) -> Unit,
    onRemoveItem: (String) -> Unit,
    onClearItems: () -> Unit,
    onTextChanged: (String) -> Unit,
    onSelectMode: (ShareMode) -> Unit,
    onStartSend: () -> Unit,
    onStopSend: () -> Unit,
    onDismissState: () -> Unit,
    onOpenNfcSettings: () -> Unit,
    onRefreshStatus: () -> Unit,
    modifier: Modifier = Modifier
) {
    // Zero-permission Android Photo Picker for Photos & Videos
    val mediaPickerLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.PickMultipleVisualMedia(20),
        onResult = { uris -> onAddUris(uris) }
    )

    // Zero-permission Storage Access Framework picker for Movies / Any Files
    val filePickerLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.OpenMultipleDocuments(),
        onResult = { uris -> onAddUris(uris) }
    )

    // Runtime permission launcher for LocalOnlyHotspot (NEARBY_WIFI_DEVICES on API 33+, Fine Location on <= 32)
    val wifiPermissionLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestMultiplePermissions(),
        onResult = {
            // Even if denied, startSendingSession gracefully falls back to same-Wi-Fi IP if available
            onStartSend()
        }
    )

    val isWaitingOrTransferring = senderState is TransferProgressState.WaitingForTap ||
        senderState is TransferProgressState.Preparing ||
        senderState is TransferProgressState.Transferring

    LazyColumn(
        modifier = modifier.fillMaxSize(),
        contentPadding = PaddingValues(16.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp)
    ) {
        item {
            NfcStatusBanner(
                status = hardwareStatus,
                onOpenSettings = onOpenNfcSettings,
                onRefresh = onRefreshStatus
            )
        }

        if (isWaitingOrTransferring) {
            item {
                Card(
                    modifier = Modifier.fillMaxWidth(),
                    colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface)
                ) {
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(16.dp),
                        horizontalAlignment = Alignment.CenterHorizontally
                    ) {
                        AnimatedNfcRadar(
                            isActive = true,
                            accentColor = MaterialTheme.colorScheme.primary,
                            centerIcon = Icons.Rounded.Nfc,
                            title = "پشت گوشی‌ها را به هم بچسبانید",
                            subtitle = "گوشی گیرنده را در صفحه «دریافت» باز کرده و ۱ تا ۲ ثانیه پشت دو گوشی را کنار هم نگه دارید"
                        )
                        Spacer(modifier = Modifier.height(8.dp))
                        TransferProgressCard(
                            state = senderState,
                            onDismiss = onDismissState
                        )
                        Spacer(modifier = Modifier.height(14.dp))
                        OutlinedButton(
                            onClick = onStopSend,
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(50.dp)
                                .testTag("stop_sending_button")
                        ) {
                            Icon(Icons.Rounded.Stop, contentDescription = "توقف ارسال")
                            Spacer(modifier = Modifier.width(8.dp))
                            Text("توقف ارسال")
                        }
                    }
                }
            }
        } else {
            item {
                TransferProgressCard(
                    state = senderState,
                    onDismiss = onDismissState
                )
            }

            if (selectedItems.isEmpty() && textMessage.isBlank()) {
                item {
                    Card(
                        modifier = Modifier.fillMaxWidth(),
                        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface)
                    ) {
                        Column(modifier = Modifier.fillMaxWidth()) {
                            Image(
                                painter = painterResource(id = R.drawable.img_nfc_tap_guide),
                                contentDescription = stringResource(R.string.cd_nfc_illustration),
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .height(165.dp),
                                contentScale = ContentScale.Crop
                            )
                            Column(modifier = Modifier.padding(14.dp)) {
                                Text(
                                    text = "انتقال آنی با تماس NFC",
                                    style = MaterialTheme.typography.titleMedium
                                )
                                Spacer(modifier = Modifier.height(4.dp))
                                Text(
                                    text = "عکس، فیلم و ویدیو با تماس NFC هماهنگ شده و با سرعت بالا منتقل می‌شوند؛ متن و فایل‌های کوچک نیز مستقیماً از طریق امواج NFC قابل ارسال‌اند.",
                                    style = MaterialTheme.typography.bodyMedium,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }
                        }
                    }
                }
            }

            // Pickers Row
            item {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    FilledTonalButton(
                        onClick = {
                            mediaPickerLauncher.launch(
                                PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageAndVideo)
                            )
                        },
                        modifier = Modifier
                            .weight(1f)
                            .height(54.dp)
                            .testTag("pick_photo_video_button")
                    ) {
                        Icon(Icons.Rounded.PhotoLibrary, contentDescription = "انتخاب عکس و ویدیو")
                        Spacer(modifier = Modifier.width(8.dp))
                        Text("عکس و ویدیو")
                    }

                    FilledTonalButton(
                        onClick = {
                            filePickerLauncher.launch(arrayOf("video/*", "image/*", "*/*"))
                        },
                        modifier = Modifier
                            .weight(1f)
                            .height(54.dp)
                            .testTag("pick_movie_file_button")
                    ) {
                        Icon(Icons.Rounded.FolderOpen, contentDescription = "انتخاب فیلم و فایل")
                        Spacer(modifier = Modifier.width(8.dp))
                        Text("فیلم و فایل")
                    }
                }
            }

            // Text / Note / URL quick share input
            item {
                OutlinedTextField(
                    value = textMessage,
                    onValueChange = onTextChanged,
                    label = { Text("متن، یادداشت یا لینک (اختیاری)") },
                    placeholder = { Text("مثلاً متن یا لینک برای تست سریع NFC…") },
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("text_payload_input"),
                    maxLines = 3
                )
            }

            // Mode selector
            item {
                Text(
                    text = "روش انتقال",
                    style = MaterialTheme.typography.titleMedium
                )
                Spacer(modifier = Modifier.height(8.dp))
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    ModeCard(
                        selected = shareMode == ShareMode.FAST_NFC_WIFI,
                        title = "NFC + هات‌اسپات سریع",
                        subtitle = "مناسب عکس، فیلم و ویدیو (بدون محدودیت حجم)",
                        icon = Icons.Rounded.Bolt,
                        onClick = { onSelectMode(ShareMode.FAST_NFC_WIFI) },
                        modifier = Modifier
                            .weight(1f)
                            .testTag("mode_fast_wifi_card")
                    )
                    ModeCard(
                        selected = shareMode == ShareMode.PURE_NFC_DIRECT,
                        title = "NFC مستقیم خالص",
                        subtitle = "بدون وای‌فای • مناسب متن و فایل زیر ۱۲۸ KB",
                        icon = Icons.Rounded.Nfc,
                        onClick = { onSelectMode(ShareMode.PURE_NFC_DIRECT) },
                        modifier = Modifier
                            .weight(1f)
                            .testTag("mode_pure_nfc_card")
                    )
                }
            }

            if (selectedItems.isNotEmpty()) {
                item {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        val totalBytes = selectedItems.sumOf { it.sizeBytes }
                        Text(
                            text = "فایل‌های انتخاب‌شده (${selectedItems.size} مورد • ${NfcShareViewModel.formatSize(totalBytes)})",
                            style = MaterialTheme.typography.titleMedium
                        )
                        IconButton(
                            onClick = onClearItems,
                            modifier = Modifier.testTag("clear_selected_button")
                        ) {
                            Icon(Icons.Rounded.Close, contentDescription = "پاک کردن همه")
                        }
                    }
                }

                items(selectedItems, key = { it.id }) { item ->
                    SelectedMediaRow(
                        item = item,
                        onRemove = { onRemoveItem(item.id) }
                    )
                }
            }

            item {
                val canSend = selectedItems.isNotEmpty() || textMessage.isNotBlank()
                Button(
                    onClick = {
                        if (shareMode == ShareMode.FAST_NFC_WIFI && selectedItems.isNotEmpty()) {
                            val perms = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                                arrayOf(Manifest.permission.NEARBY_WIFI_DEVICES)
                            } else {
                                arrayOf(Manifest.permission.ACCESS_FINE_LOCATION)
                            }
                            wifiPermissionLauncher.launch(perms)
                        } else {
                            onStartSend()
                        }
                    },
                    enabled = canSend,
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(56.dp)
                        .testTag("start_nfc_send_button"),
                    colors = ButtonDefaults.buttonColors(
                        containerColor = MaterialTheme.colorScheme.primary,
                        contentColor = MaterialTheme.colorScheme.onPrimary
                    )
                ) {
                    Icon(Icons.Rounded.Nfc, contentDescription = "آماده‌سازی ارسال NFC")
                    Spacer(modifier = Modifier.width(8.dp))
                    Text(
                        text = "آماده ارسال با NFC",
                        style = MaterialTheme.typography.titleMedium
                    )
                }
            }
        }
    }
}

@Composable
private fun ModeCard(
    selected: Boolean,
    title: String,
    subtitle: String,
    icon: androidx.compose.ui.graphics.vector.ImageVector,
    onClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    Surface(
        onClick = onClick,
        modifier = modifier,
        shape = MaterialTheme.shapes.medium,
        color = if (selected) {
            MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.55f)
        } else {
            MaterialTheme.colorScheme.surface
        },
        border = BorderStroke(
            width = if (selected) 1.5.dp else 1.dp,
            color = if (selected) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.outline
        )
    ) {
        Column(modifier = Modifier.padding(12.dp)) {
            Icon(
                imageVector = icon,
                contentDescription = title,
                tint = if (selected) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.size(22.dp)
            )
            Spacer(modifier = Modifier.height(6.dp))
            Text(
                text = title,
                style = MaterialTheme.typography.labelLarge,
                color = MaterialTheme.colorScheme.onSurface
            )
            Spacer(modifier = Modifier.height(2.dp))
            Text(
                text = subtitle,
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }
    }
}

@Composable
private fun SelectedMediaRow(
    item: SelectedMediaItem,
    onRemove: () -> Unit
) {
    Card(
        modifier = Modifier.fillMaxWidth(),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface)
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(10.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Surface(
                modifier = Modifier
                    .size(54.dp)
                    .clip(MaterialTheme.shapes.small),
                color = MaterialTheme.colorScheme.surfaceVariant
            ) {
                Box(contentAlignment = Alignment.Center) {
                    if (item.kind == MediaKind.PHOTO && item.uri != null) {
                        AsyncImage(
                            model = item.uri,
                            contentDescription = stringResource(R.string.cd_media_thumbnail),
                            contentScale = ContentScale.Crop,
                            modifier = Modifier.fillMaxSize()
                        )
                    } else {
                        Icon(
                            imageVector = when (item.kind) {
                                MediaKind.VIDEO -> Icons.Rounded.Videocam
                                else -> Icons.AutoMirrored.Rounded.InsertDriveFile
                            },
                            contentDescription = item.displayName,
                            tint = MaterialTheme.colorScheme.primary,
                            modifier = Modifier.size(26.dp)
                        )
                    }
                }
            }
            Spacer(modifier = Modifier.width(12.dp))
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = item.displayName,
                    style = MaterialTheme.typography.bodyLarge,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
                Text(
                    text = "${NfcShareViewModel.formatSize(item.sizeBytes)} • ${
                        when (item.kind) {
                            MediaKind.PHOTO -> "تصویر"
                            MediaKind.VIDEO -> "ویدیو / فیلم"
                            else -> "فایل"
                        }
                    }",
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
            IconButton(
                onClick = onRemove,
                modifier = Modifier.testTag("remove_item_${item.id}")
            ) {
                Icon(
                    imageVector = Icons.Rounded.Close,
                    contentDescription = "حذف فایل"
                )
            }
        }
    }
}
