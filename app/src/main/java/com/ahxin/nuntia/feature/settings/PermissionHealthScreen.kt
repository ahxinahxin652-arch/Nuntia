package com.ahxin.nuntia.feature.settings

import android.Manifest
import android.os.Build
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material3.Button
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LifecycleEventEffect
import com.ahxin.nuntia.core.rom.RomStrategyProvider
import com.ahxin.nuntia.core.rom.RomType
import com.ahxin.nuntia.core.scheduler.AlarmRescheduler
import com.ahxin.nuntia.ui.components.SettingsGroupCard
import com.ahxin.nuntia.ui.components.SettingsRowDivider
import com.ahxin.nuntia.ui.components.SettingsSectionTitle
import com.ahxin.nuntia.ui.theme.StatusSuccess
import com.ahxin.nuntia.ui.theme.StatusWarning
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import org.koin.compose.koinInject

/**
 * 权限体检与分 ROM 保活指引页面（S6）。
 *
 * @description 自动识别当前设备 ROM 类型（标准 Android / 小米 / 华为荣耀 / OPPO 系 / vivo 系），精简展示 6 项核心权限状态（含后台弹出界面）并完整保留机型专属保活指引与快捷跳转入口。
 * @author Ahxin
 * @date 2026-11-24
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun PermissionHealthScreen(
    onBack: () -> Unit,
    alarmRescheduler: AlarmRescheduler = koinInject()
) {
    val context = LocalContext.current
    val currentStrategy = remember { RomStrategyProvider.current() }
    val scope = rememberCoroutineScope()
    var status by remember { mutableStateOf(PermissionChecker.check(context)) }

    val romTabs = remember {
        listOf(
            RomType.XIAOMI to "小米",
            RomType.HUAWEI_HONOR to "华为",
            RomType.OPPO_FAMILY to "OPPO",
            RomType.VIVO_FAMILY to "vivo",
            RomType.AOSP_STANDARD to "原生"
        )
    }
    val initialTabIdx = remember(currentStrategy.romType) {
        romTabs.indexOfFirst { it.first == currentStrategy.romType }.coerceAtLeast(0)
    }
    var selectedRomIdx by remember { mutableIntStateOf(initialTabIdx) }

    LifecycleEventEffect(Lifecycle.Event.ON_RESUME) {
        val updated = PermissionChecker.check(context)
        val exactChanged = updated.exactAlarmGranted != status.exactAlarmGranted
        status = updated
        scope.launch(Dispatchers.IO) {
            runCatching {
                if (exactChanged) {
                    alarmRescheduler.rescheduleNext()
                } else {
                    alarmRescheduler.rescheduleIfStaleOrUnregistered()
                }
            }
        }
    }

    val notificationLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestPermission()
    ) {
        status = PermissionChecker.check(context)
    }

    Scaffold(
        containerColor = MaterialTheme.colorScheme.background,
        topBar = {
            TopAppBar(
                colors = TopAppBarDefaults.topAppBarColors(
                    containerColor = MaterialTheme.colorScheme.background
                ),
                navigationIcon = {
                    IconButton(onClick = onBack) {
                        Icon(Icons.AutoMirrored.Rounded.ArrowBack, contentDescription = "返回设置")
                    }
                },
                title = {
                    Text(
                        "权限体检 (${status.readyCount}/${status.totalCount})",
                        style = MaterialTheme.typography.titleMedium
                    )
                }
            )
        }
    ) { innerPadding ->
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(innerPadding)
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 16.dp)
                .padding(bottom = 28.dp)
        ) {
            // 当前系统自动识别的 ROM 策略卡片（极简单行）
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(top = 6.dp)
                    .clip(RoundedCornerShape(18.dp))
                    .background(MaterialTheme.colorScheme.primaryContainer)
                    .padding(horizontal = 16.dp, vertical = 12.dp)
            ) {
                Text(
                    text = "当前系统策略：${currentStrategy.displayName}",
                    style = MaterialTheme.typography.labelLarge,
                    color = MaterialTheme.colorScheme.onPrimaryContainer,
                    fontWeight = FontWeight.SemiBold
                )
            }

            SettingsSectionTitle("核心权限状态")
            SettingsGroupCard {
                PermissionRow(
                    title = "通知权限",
                    badgeText = if (status.notificationsGranted) "已就绪" else "去开启",
                    badgeColor = if (status.notificationsGranted) StatusSuccess else StatusWarning,
                    onAction = {
                        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU && !status.notificationsGranted) {
                            notificationLauncher.launch(Manifest.permission.POST_NOTIFICATIONS)
                        } else {
                            PermissionChecker.openNotificationSettings(context)
                        }
                    }
                )
                PermissionRow(
                    title = "精确闹钟权限",
                    subtitle = if (status.exactAlarmGranted) null else "未开启将降级并延迟 5–15 分钟",
                    badgeText = if (status.exactAlarmGranted) "已就绪" else "去开启",
                    badgeColor = if (status.exactAlarmGranted) StatusSuccess else StatusWarning,
                    onAction = { PermissionChecker.openExactAlarmSettings(context) }
                )
                PermissionRow(
                    title = "悬浮窗权限",
                    badgeText = if (status.overlayGranted) "已就绪" else "去开启",
                    badgeColor = if (status.overlayGranted) StatusSuccess else StatusWarning,
                    onAction = { PermissionChecker.openOverlaySettings(context) }
                )
                PermissionRow(
                    title = "全屏通知权限",
                    badgeText = if (status.fullScreenIntentGranted) "已就绪" else "去开启",
                    badgeColor = if (status.fullScreenIntentGranted) StatusSuccess else StatusWarning,
                    onAction = { PermissionChecker.openFullScreenIntentSettings(context) }
                )
                PermissionRow(
                    title = "后台无限制运行",
                    badgeText = if (status.batteryUnrestricted) "已就绪" else "去开启",
                    badgeColor = if (status.batteryUnrestricted) StatusSuccess else StatusWarning,
                    onAction = { PermissionChecker.openCompliantBatterySettings(context) }
                )
                val (bgPopupBadge, bgPopupColor) = when (status.backgroundPopupStatus) {
                    BackgroundPopupStatus.GRANTED -> "已就绪" to StatusSuccess
                    BackgroundPopupStatus.MISSING -> "去开启" to StatusWarning
                    BackgroundPopupStatus.MANUAL_CHECK -> "去核查" to MaterialTheme.colorScheme.primary
                }
                PermissionRow(
                    title = "后台弹出界面",
                    badgeText = bgPopupBadge,
                    badgeColor = bgPopupColor,
                    showDivider = false,
                    onAction = {
                        PermissionChecker.openBackgroundPopupPermissionSettings(context, currentStrategy)
                    }
                )
            }

            SettingsSectionTitle("机型专属保活指引")
            SettingsGroupCard {
                Column(
                    modifier = Modifier.padding(16.dp),
                    verticalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                    Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        romTabs.forEachIndexed { idx, (_, brandLabel) ->
                            val selected = selectedRomIdx == idx
                            Box(
                                modifier = Modifier
                                    .weight(1f)
                                    .clip(RoundedCornerShape(12.dp))
                                    .background(
                                        if (selected) MaterialTheme.colorScheme.primaryContainer
                                        else MaterialTheme.colorScheme.surfaceVariant
                                    )
                                    .clickable { selectedRomIdx = idx }
                                    .padding(vertical = 8.dp),
                                contentAlignment = Alignment.Center
                            ) {
                                Text(
                                    text = brandLabel,
                                    style = MaterialTheme.typography.labelMedium,
                                    color = if (selected) MaterialTheme.colorScheme.primary
                                    else MaterialTheme.colorScheme.onSurfaceVariant,
                                    fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Normal
                                )
                            }
                        }
                    }

                    val viewedStrategy = RomStrategyProvider.forRom(romTabs[selectedRomIdx].first)
                    Text(
                        text = viewedStrategy.keepAliveGuideSteps,
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )

                    if (currentStrategy.isOemCustomized) {
                        Button(
                            onClick = { PermissionChecker.openOemAutoStartOrDetails(context, currentStrategy) },
                            shape = RoundedCornerShape(14.dp),
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Text("一键跳转本机后台/自启动管理")
                        }
                    }
                    OutlinedButton(
                        onClick = { PermissionChecker.openAppDetails(context) },
                        shape = RoundedCornerShape(14.dp),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Text("打开系统「应用信息」")
                    }
                }
            }
        }
    }
}

@Composable
private fun PermissionRow(
    title: String,
    subtitle: String? = null,
    badgeText: String,
    badgeColor: Color,
    showDivider: Boolean = true,
    onAction: () -> Unit
) {
    Column {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .clickable(onClick = onAction)
                .padding(horizontal = 16.dp, vertical = 14.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween
        ) {
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = title,
                    style = MaterialTheme.typography.bodyLarge,
                    color = MaterialTheme.colorScheme.onSurface
                )
                if (!subtitle.isNullOrBlank()) {
                    Text(
                        text = subtitle,
                        style = MaterialTheme.typography.bodySmall,
                        color = StatusWarning,
                        modifier = Modifier.padding(top = 2.dp)
                    )
                }
            }
            Box(
                modifier = Modifier
                    .padding(start = 12.dp)
                    .clip(RoundedCornerShape(20.dp))
                    .background(badgeColor.copy(alpha = 0.14f))
                    .padding(horizontal = 12.dp, vertical = 6.dp)
            ) {
                Text(
                    text = badgeText,
                    style = MaterialTheme.typography.labelMedium,
                    color = badgeColor,
                    fontWeight = FontWeight.SemiBold
                )
            }
        }
        if (showDivider) {
            SettingsRowDivider()
        }
    }
}
