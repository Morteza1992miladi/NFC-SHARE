package com.example.ui.screens

import android.app.Activity
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Download
import androidx.compose.material.icons.rounded.Folder
import androidx.compose.material.icons.rounded.Sensors
import androidx.compose.material.icons.rounded.Stop
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.dp
import com.example.model.NfcHardwareStatus
import com.example.model.TransferProgressState
import com.example.ui.components.AnimatedNfcRadar
import com.example.ui.components.NfcStatusBanner
import com.example.ui.components.TransferProgressCard

@Composable
fun ReceiveScreen(
    hardwareStatus: NfcHardwareStatus,
    isReceivingActive: Boolean,
    receiverState: TransferProgressState,
    onStartReceive: (Activity) -> Unit,
    onStopReceive: (Activity) -> Unit,
    onDismissState: () -> Unit,
    onOpenNfcSettings: () -> Unit,
    onRefreshStatus: () -> Unit,
    onNavigateToHistory: () -> Unit,
    modifier: Modifier = Modifier
) {
    val activity = LocalContext.current as? Activity

    DisposableEffect(activity) {
        if (activity != null && hardwareStatus.hasNfcFeature && hardwareStatus.isNfcEnabled) {
            onStartReceive(activity)
        }
        onDispose {
            if (activity != null) {
                onStopReceive(activity)
            }
        }
    }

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
                        isActive = isReceivingActive,
                        accentColor = if (isReceivingActive) {
                            MaterialTheme.colorScheme.secondary
                        } else {
                            MaterialTheme.colorScheme.onSurfaceVariant
                        },
                        centerIcon = if (isReceivingActive) Icons.Rounded.Sensors else Icons.Rounded.Download,
                        title = if (isReceivingActive) {
                            "گوش به زنگ NFC…"
                        } else {
                            "آماده فعال‌سازی دریافت"
                        },
                        subtitle = if (isReceivingActive) {
                            "گوشی فرستنده را به پشت این گوشی بچسبانید تا عکس، فیلم یا متن منتقل شود"
                        } else {
                            "برای خواندن داده از گوشی فرستنده، حالت دریافت را فعال کنید"
                        }
                    )

                    Spacer(modifier = Modifier.height(12.dp))

                    if (isReceivingActive) {
                        OutlinedButton(
                            onClick = { activity?.let(onStopReceive) },
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(50.dp)
                                .testTag("stop_receive_button")
                        ) {
                            Icon(Icons.Rounded.Stop, contentDescription = "توقف دریافت")
                            Spacer(modifier = Modifier.width(8.dp))
                            Text("توقف اسکن NFC")
                        }
                    } else {
                        Button(
                            onClick = { activity?.let(onStartReceive) },
                            enabled = hardwareStatus.hasNfcFeature && hardwareStatus.isNfcEnabled,
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(54.dp)
                                .testTag("start_receive_button"),
                            colors = ButtonDefaults.buttonColors(
                                containerColor = MaterialTheme.colorScheme.secondary,
                                contentColor = MaterialTheme.colorScheme.onSecondary
                            )
                        ) {
                            Icon(Icons.Rounded.Sensors, contentDescription = "فعال‌سازی دریافت")
                            Spacer(modifier = Modifier.width(8.dp))
                            Text("فعال‌سازی دریافت NFC")
                        }
                    }
                }
            }
        }

        item {
            TransferProgressCard(
                state = receiverState,
                onDismiss = onDismissState
            )
        }

        if (receiverState is TransferProgressState.Completed) {
            item {
                FilledTonalButton(
                    onClick = onNavigateToHistory,
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(52.dp)
                        .testTag("view_received_files_button")
                ) {
                    Icon(Icons.Rounded.Folder, contentDescription = "مشاهده فایل‌های دریافتی")
                    Spacer(modifier = Modifier.width(8.dp))
                    Text("مشاهده در دریافتی‌ها")
                }
            }
        }
    }
}
