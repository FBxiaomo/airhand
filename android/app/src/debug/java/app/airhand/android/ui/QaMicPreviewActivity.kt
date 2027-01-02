package app.airhand.android.ui

import android.os.Bundle
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.FilterChip
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import app.airhand.android.R
import app.airhand.android.controller.MicCapture
import app.airhand.android.core.MicState
import app.airhand.android.core.OsKind
import app.airhand.android.ui.session.MicForwardingControl
import app.airhand.android.ui.theme.AirhandTheme

/**
 * 仅限 debug 构建的离线 UI 预览入口（不进入 release 包）：
 * 直接复用生产组件 [MicForwardingControl] 与 [Messages.micHint]，用于在无网络离线模拟器中
 * 验证会话侧边栏快捷卡片与音频页中麦克风转发开关的各状态渲染与交互。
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
    READY("待机就绪", MicState.READY, enabled = false, capturing = false),
    PREPARING("创建准备", MicState.PREPARING, enabled = true, capturing = false),
    LIVE("正在发送", MicState.READY, enabled = true, capturing = true),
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
    var scenario by remember { mutableStateOf(QaMicScenario.READY) }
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
                Text("Motide · 麦克风转发离线预览 (QA Fixture)", style = MaterialTheme.typography.titleMedium)
                Text(
                    "复用生产 MicForwardingControl 与 Messages.micHint，验证快捷卡片与音频页状态展示",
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

            Column(
                Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 12.dp)
                    .clip(RoundedCornerShape(20.dp))
                    .background(MaterialTheme.colorScheme.surfaceContainerLow)
                    .padding(vertical = 12.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                Text(
                    stringResource(R.string.menu_quick),
                    Modifier.padding(horizontal = 16.dp),
                    style = MaterialTheme.typography.titleSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                MicForwardingControl(
                    state = scenario.state,
                    enabled = scenario.enabled,
                    capturing = scenario.capturing,
                    error = scenario.error,
                    detail = scenario.detail,
                    os = OsKind.WINDOWS,
                    compactCard = true,
                    onToggle = { on -> scenario = if (on) QaMicScenario.LIVE else QaMicScenario.READY },
                )
                Spacer(Modifier.height(4.dp))
                Text(
                    stringResource(R.string.cat_audio),
                    Modifier.padding(horizontal = 16.dp),
                    style = MaterialTheme.typography.titleSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                MicForwardingControl(
                    state = scenario.state,
                    enabled = scenario.enabled,
                    capturing = scenario.capturing,
                    error = scenario.error,
                    detail = scenario.detail,
                    os = OsKind.WINDOWS,
                    compactCard = false,
                    onToggle = { on -> scenario = if (on) QaMicScenario.LIVE else QaMicScenario.READY },
                )
            }
        }
    }
}
