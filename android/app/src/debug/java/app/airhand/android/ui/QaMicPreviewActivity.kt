package app.airhand.android.ui

import android.os.Bundle
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.VolumeUp
import androidx.compose.material.icons.outlined.Keyboard
import androidx.compose.material.icons.outlined.StayCurrentLandscape
import androidx.compose.material3.FilterChip
import androidx.compose.material3.LocalContentColor
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import app.airhand.android.R
import app.airhand.android.controller.MicCapture
import app.airhand.android.core.MicState
import app.airhand.android.core.OsKind
import app.airhand.android.ui.session.MicForwardingControl
import app.airhand.android.ui.session.MicQuickAction
import app.airhand.android.ui.session.NoticePill
import app.airhand.android.ui.theme.AirhandTheme

/**
 * 仅限 debug 构建的离线 UI 预览入口（不进入 release 包）：
 * 按侧边栏 GlassSidePanel 的深色毛玻璃配色，直接复用生产组件 [MicQuickAction]、[NoticePill] 与
 * [MicForwardingControl]，在无网络离线模拟器中验证侧边栏麦克风一键开关与异常提示。
 */
class QaMicPreviewActivity : AirhandActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        setContent {
            AirhandTheme {
                QaMicPreviewScreen()
            }
        }
    }
}

private enum class QaMicScenario(
    val label: String,
    val state: MicState,
    val enabled: Boolean,
    val capturing: Boolean,
    val error: MicCapture.Error? = null,
    val detail: String? = null,
) {
    OFF("关闭态", MicState.READY, enabled = false, capturing = false),
    PREPARING("准备中", MicState.PREPARING, enabled = true, capturing = false),
    LIVE("已开启", MicState.READY, enabled = true, capturing = true),
    DISABLED(
        "设备停用",
        MicState.FAILED,
        enabled = true,
        capturing = false,
        detail = "Airhand Microphone is disabled in the Windows sound settings",
    ),
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun QaMicPreviewScreen() {
    var scenario by remember { mutableStateOf(QaMicScenario.OFF) }
    val ctx = LocalContext.current
    val panelColors = MaterialTheme.colorScheme.copy(
        primary = Color(0xFFACD6FF), onPrimary = Color(0xFF112342),
        onSurface = Color(0xFFF5F8FF), onSurfaceVariant = Color(0xFFCAD3E5),
        outline = Color(0x66D6E5FF), outlineVariant = Color(0x2ED6E5FF),
        error = Color(0xFFFF9EA6),
    )
    Surface(Modifier.fillMaxSize(), color = MaterialTheme.colorScheme.background) {
        Column(
            Modifier
                .fillMaxSize()
                .safeDrawingPadding()
                .verticalScroll(rememberScrollState())
                .padding(vertical = 16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Column(Modifier.padding(horizontal = 16.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                Text("Motide · 侧边栏麦克风按钮离线预览 (QA Fixture)", style = MaterialTheme.typography.titleMedium)
                Text(
                    "直接复用生产 MicQuickAction（点按钮即可一键开/关）与音频页开关",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    for (item in QaMicScenario.entries) {
                        FilterChip(
                            selected = scenario == item,
                            onClick = { scenario = item },
                            label = { Text(item.label) },
                        )
                    }
                }
            }

            // 模拟真实侧边栏深色毛玻璃面板
            val shape = RoundedCornerShape(24.dp)
            Box(
                Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 16.dp)
                    .clip(shape)
                    .background(Brush.linearGradient(listOf(Color(0xDA27324B), Color(0xCF0E1525), Color(0xD21B2041))))
                    .border(1.dp, Brush.linearGradient(listOf(Color(0x7FFFFFFF), Color(0x22FFFFFF), Color(0x55ACCFFF))), shape),
            ) {
                MaterialTheme(colorScheme = panelColors) {
                    CompositionLocalProvider(LocalContentColor provides panelColors.onSurface) {
                        Column(Modifier.fillMaxWidth().padding(vertical = 16.dp)) {
                            Text(
                                stringResource(R.string.menu_quick),
                                Modifier.padding(horizontal = 16.dp),
                                style = MaterialTheme.typography.titleSmall,
                                color = panelColors.onSurfaceVariant,
                            )
                            Spacer(Modifier.height(10.dp))
                            Row(
                                Modifier.fillMaxWidth().padding(horizontal = SessionControlMetrics.inset).height(IntrinsicSize.Min),
                                horizontalArrangement = Arrangement.spacedBy(SessionControlMetrics.gap),
                            ) {
                                SessionControlCell(
                                    stringResource(R.string.menu_keyboard),
                                    Modifier.weight(1f).fillMaxHeight(),
                                    icon = Icons.Outlined.Keyboard,
                                    tier = QuickCellTier.TOOL,
                                ) {}
                                SessionControlCell(
                                    stringResource(R.string.menu_sound_on),
                                    Modifier.weight(1f).fillMaxHeight(),
                                    selected = true,
                                    icon = Icons.AutoMirrored.Outlined.VolumeUp,
                                    tier = QuickCellTier.TOOL,
                                ) {}
                            }
                            Spacer(Modifier.height(SessionControlMetrics.gap))
                            Row(
                                Modifier.fillMaxWidth().padding(horizontal = SessionControlMetrics.inset).height(IntrinsicSize.Min),
                                horizontalArrangement = Arrangement.spacedBy(SessionControlMetrics.gap),
                            ) {
                                MicQuickAction(
                                    state = scenario.state,
                                    enabled = scenario.enabled,
                                    capturing = scenario.capturing,
                                    error = scenario.error,
                                    modifier = Modifier.weight(1f).fillMaxHeight(),
                                    onClick = {
                                        scenario = if (scenario.enabled) QaMicScenario.OFF else QaMicScenario.LIVE
                                    },
                                )
                                SessionControlCell(
                                    stringResource(R.string.menu_to_landscape),
                                    Modifier.weight(1f).fillMaxHeight(),
                                    icon = Icons.Outlined.StayCurrentLandscape,
                                    tier = QuickCellTier.TOOL,
                                ) {}
                            }

                            if (Messages.micHasProblem(scenario.state, scenario.enabled, scenario.error)) {
                                Spacer(Modifier.height(10.dp))
                                Box(Modifier.fillMaxWidth().padding(horizontal = 14.dp)) {
                                    NoticePill(
                                        Messages.micHint(
                                            ctx,
                                            scenario.state,
                                            scenario.enabled,
                                            scenario.capturing,
                                            scenario.error,
                                            scenario.detail,
                                            OsKind.WINDOWS,
                                        ),
                                    ) { scenario = QaMicScenario.OFF }
                                }
                            }

                            Spacer(Modifier.height(16.dp))
                            Text(
                                stringResource(R.string.cat_audio),
                                Modifier.padding(horizontal = 16.dp),
                                style = MaterialTheme.typography.titleSmall,
                                color = panelColors.onSurfaceVariant,
                            )
                            Spacer(Modifier.height(6.dp))
                            MicForwardingControl(
                                state = scenario.state,
                                enabled = scenario.enabled,
                                capturing = scenario.capturing,
                                error = scenario.error,
                                detail = scenario.detail,
                                os = OsKind.WINDOWS,
                                onToggle = { on -> scenario = if (on) QaMicScenario.LIVE else QaMicScenario.OFF },
                            )
                        }
                    }
                }
            }
        }
    }
}
