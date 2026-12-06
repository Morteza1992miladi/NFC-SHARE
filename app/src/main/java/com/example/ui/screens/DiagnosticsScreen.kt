package com.example.ui.screens

import android.app.Activity
import androidx.compose.foundation.layout.Arrangement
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
import androidx.compose.material.icons.rounded.BugReport
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.ClearAll
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.Contactless
import androidx.compose.material.icons.rounded.Stop
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.dp
import com.example.model.NfcDiagnosticEvent
import com.example.model.NfcHardwareStatus
import com.example.model.TagInspectionResult
import com.example.ui.components.AnimatedNfcRadar
import com.example.ui.components.NfcStatusBanner
import com.example.ui.theme.JetBrainsMonoFamily

@Composable
fun DiagnosticsScreen(
    hardwareStatus: NfcHardwareStatus,
    isDiagnosticActive: Boolean,
    tagInspection: TagInspectionResult?,
    apduLogs: List<NfcDiagnosticEvent>,
    onStartDiagnostic: (Activity) -> Unit,
    onStopDiagnostic: (Activity) -> Unit,
    onClearLogs: () -> Unit,
    onOpenNfcSettings: () -> Unit,
    onRefreshStatus: () -> Unit,
    modifier: Modifier = Modifier
) {
    val activity = LocalContext.current as? Activity

    DisposableEffect(activity) {
        onDispose {
            if (activity != null) {
                onStopDiagnostic(activity)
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

        // Hardware capabilities checklist
        item {
            Card(
                modifier = Modifier.fillMaxWidth(),
                colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface)
            ) {
                Column(modifier = Modifier.padding(16.dp)) {
                    Text(
                        text = "بررسی سخت‌افزار گوشی (${hardwareStatus.deviceName})",
                        style = MaterialTheme.typography.titleMedium
                    )
                    Spacer(modifier = Modifier.height(10.dp))
                    CapabilityRow("تراشه سخت‌افزاری NFC", hardwareStatus.hasNfcFeature)
                    CapabilityRow("وضعیت روشن بودن NFC", hardwareStatus.isNfcEnabled)
                    CapabilityRow("شبیه‌سازی کارت HCE (ارسال به گوشی دیگر)", hardwareStatus.hasHceFeature)
                    Spacer(modifier = Modifier.height(6.dp))
                    Text(
                        text = "IP محلی: ${hardwareStatus.localIps.firstOrNull() ?: "متصل به وای‌فای نیست"}",
                        style = MaterialTheme.typography.labelSmall,
                        fontFamily = JetBrainsMonoFamily,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            }
        }

        // Live Tag / Phone NFC Hardware Test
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
                        isActive = isDiagnosticActive,
                        accentColor = MaterialTheme.colorScheme.primary,
                        centerIcon = Icons.Rounded.Contactless,
                        title = "آزمایش زنده سخت‌افزار NFC",
                        subtitle = "حالت تست را بزنید و یک کارت مترو، کارت بانکی، تگ NFC یا گوشی دوم را به پشت گوشی بچسبانید"
                    )

                    Spacer(modifier = Modifier.height(8.dp))

                    if (isDiagnosticActive) {
                        OutlinedButton(
                            onClick = { activity?.let(onStopDiagnostic) },
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(48.dp)
                                .testTag("stop_diagnostic_button")
                        ) {
                            Icon(Icons.Rounded.Stop, contentDescription = "توقف تست")
                            Spacer(modifier = Modifier.width(8.dp))
                            Text("توقف اسکن آزمایشی")
                        }
                    } else {
                        Button(
                            onClick = { activity?.let(onStartDiagnostic) },
                            enabled = hardwareStatus.hasNfcFeature && hardwareStatus.isNfcEnabled,
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(52.dp)
                                .testTag("start_diagnostic_button"),
                            colors = ButtonDefaults.buttonColors(
                                containerColor = MaterialTheme.colorScheme.primary,
                                contentColor = MaterialTheme.colorScheme.onPrimary
                            )
                        ) {
                            Icon(Icons.Rounded.BugReport, contentDescription = "شروع تست NFC")
                            Spacer(modifier = Modifier.width(8.dp))
                            Text("شروع تست سخت‌افزار NFC")
                        }
                    }
                }
            }
        }

        if (tagInspection != null) {
            item {
                Card(
                    modifier = Modifier.fillMaxWidth(),
                    colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.secondaryContainer)
                ) {
                    Column(modifier = Modifier.padding(16.dp)) {
                        Text(
                            text = "نتیجه شناسایی تگ / گوشی (${tagInspection.detectedAt})",
                            style = MaterialTheme.typography.titleMedium,
                            color = MaterialTheme.colorScheme.onSecondaryContainer
                        )
                        Spacer(modifier = Modifier.height(6.dp))
                        Text(
                            text = "UID: ${tagInspection.uidHex}",
                            style = MaterialTheme.typography.labelSmall,
                            fontFamily = JetBrainsMonoFamily,
                            color = MaterialTheme.colorScheme.onSecondaryContainer
                        )
                        Text(
                            text = "فناوری‌ها: ${tagInspection.techList.joinToString(" • ")}",
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSecondaryContainer
                        )
                        Text(
                            text = "وضعیت هم‌رسان: ${tagInspection.hcePingStatus}",
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSecondaryContainer
                        )
                        if (tagInspection.ndefRecords.isNotEmpty()) {
                            Spacer(modifier = Modifier.height(6.dp))
                            tagInspection.ndefRecords.forEach { rec ->
                                Text(
                                    text = "NDEF: $rec",
                                    style = MaterialTheme.typography.bodyMedium,
                                    color = MaterialTheme.colorScheme.onSecondaryContainer
                                )
                            }
                        }
                    }
                }
            }
        }

        // Live APDU Packet Log
        item {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    text = "گزارش زنده بسته‌های NFC (APDU Log)",
                    style = MaterialTheme.typography.titleMedium
                )
                if (apduLogs.isNotEmpty()) {
                    IconButton(
                        onClick = onClearLogs,
                        modifier = Modifier.testTag("clear_apdu_logs_button")
                    ) {
                        Icon(Icons.Rounded.ClearAll, contentDescription = "پاک کردن گزارش")
                    }
                }
            }
        }

        if (apduLogs.isEmpty()) {
            item {
                Surface(
                    modifier = Modifier.fillMaxWidth(),
                    shape = MaterialTheme.shapes.medium,
                    color = MaterialTheme.colorScheme.surface
                ) {
                    Text(
                        text = "هنوز رویدادی ثبت نشده است. با شروع ارسال، دریافت یا تست NFC بسته‌های ارسالی و دریافتی اینجا نمایش داده می‌شوند.",
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.padding(14.dp)
                    )
                }
            }
        } else {
            items(apduLogs, key = { it.id }) { log ->
                Surface(
                    modifier = Modifier.fillMaxWidth(),
                    shape = MaterialTheme.shapes.small,
                    color = MaterialTheme.colorScheme.surface
                ) {
                    Column(modifier = Modifier.padding(10.dp)) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween
                        ) {
                            Text(
                                text = "[${log.direction}] ${log.summary}",
                                style = MaterialTheme.typography.bodyMedium,
                                modifier = Modifier.weight(1f)
                            )
                            Text(
                                text = log.timestamp,
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                        if (log.hexPreview != null) {
                            Spacer(modifier = Modifier.height(4.dp))
                            Text(
                                text = log.hexPreview,
                                style = MaterialTheme.typography.labelSmall,
                                fontFamily = JetBrainsMonoFamily,
                                color = MaterialTheme.colorScheme.primary
                            )
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun CapabilityRow(label: String, supported: Boolean) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(vertical = 4.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Icon(
            imageVector = if (supported) Icons.Rounded.CheckCircle else Icons.Rounded.Close,
            contentDescription = label,
            tint = if (supported) MaterialTheme.colorScheme.secondary else MaterialTheme.colorScheme.error,
            modifier = Modifier.size(20.dp)
        )
        Spacer(modifier = Modifier.width(10.dp))
        Text(
            text = label,
            style = MaterialTheme.typography.bodyLarge
        )
    }
}
