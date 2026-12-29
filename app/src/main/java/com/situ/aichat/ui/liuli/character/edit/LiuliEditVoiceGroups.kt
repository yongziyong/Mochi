package com.situ.aichat.ui.liuli.character.edit

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import com.situ.aichat.R
import com.situ.aichat.tts.SystemVoiceOption
import com.situ.aichat.tts.VoiceGender
import com.situ.aichat.ui.character.CharacterEditState
import com.situ.aichat.ui.character.CharacterEditText
import com.situ.aichat.ui.character.CharacterVoiceText
import com.situ.aichat.ui.character.EMOTION_OPTIONS
import com.situ.aichat.ui.character.emotionLabel
import com.situ.aichat.ui.character.snapTtsSpeed
import com.situ.aichat.ui.designsystem.AppActionIcons
import com.situ.aichat.ui.designsystem.AppTheme
import com.situ.aichat.ui.designsystem.AppTypography
import com.situ.aichat.ui.liuli.designsystem.LiuliButton
import com.situ.aichat.ui.liuli.designsystem.LiuliButtonStyle
import com.situ.aichat.ui.liuli.designsystem.LiuliMenuEntry
import com.situ.aichat.ui.liuli.designsystem.LiuliSpinner
import com.situ.aichat.ui.liuli.page.LiuliGroup
import com.situ.aichat.ui.liuli.page.LiuliInputRow
import com.situ.aichat.ui.liuli.page.LiuliMenuRow
import com.situ.aichat.ui.liuli.page.LiuliNavRow
import com.situ.aichat.ui.liuli.page.LiuliRowBase
import com.situ.aichat.ui.liuli.page.LiuliSliderRow
import com.situ.aichat.ui.liuli.page.LiuliToggleRow
import com.situ.aichat.ui.settings.systemVoiceQualityLabel
import kotlin.math.roundToInt

/**
 * 语音组（§4.9）：远程音色 ID / 系统音色（展开即拉取）/ 情绪（两菜单互斥）/ 语速（0.05 吸附）/ 音调 / 试听。
 * 写死的中文一律读暖陶同一组常量 [CharacterVoiceText]。
 */
@Composable
internal fun LiuliEditVoiceGroup(
    state: CharacterEditState,
    systemVoices: List<SystemVoiceOption>,
    previewBusy: Boolean,
    previewError: String?,
    onLoadSystemVoices: () -> Unit,
    onPreview: () -> Unit,
    onUpdate: ((CharacterEditState) -> CharacterEditState) -> Unit,
    modifier: Modifier = Modifier,
) {
    val colors = AppTheme.colors
    var sysOpen by remember { mutableStateOf(false) }
    var emoOpen by remember { mutableStateOf(false) }
    LiuliGroup(modifier = modifier, header = stringResource(R.string.char_section_voice), footer = CharacterVoiceText.FOOTER) {
        LiuliInputRow(
            label = CharacterVoiceText.REMOTE_ID_LABEL,
            value = state.remoteVoiceID,
            onValueChange = { v -> onUpdate { it.copy(remoteVoiceID = v) } },
            placeholder = CharacterVoiceText.REMOTE_ID_PLACEHOLDER,
            supportingText = CharacterVoiceText.REMOTE_ID_FOOTER,
            supportingIsError = false,
            divider = false,
        )
        // 系统音色：内联展开列表（不用弹窗菜单——弹窗不可滚动、音色多时溢出屏外点不到；
        // 内联随页面滚动，展开时收键盘不遮挡）。男女分组 + 编号名由引擎层去重生成。
        val focusManager = LocalFocusManager.current
        val selectedVoiceName = systemVoices.firstOrNull { it.id == state.voiceIdentifier }?.displayName
        LiuliNavRow(
            title = CharacterVoiceText.SYSTEM_VOICE_LABEL,
            value = when {
                state.voiceIdentifier.isEmpty() -> CharacterVoiceText.SYSTEM_VOICE_DEFAULT
                selectedVoiceName != null -> selectedVoiceName
                else -> state.voiceIdentifier
            },
            subtitle = "点选即试听，点右上「保存」后生效",
            onClick = {
                focusManager.clearFocus() // 收键盘，列表不被遮
                sysOpen = !sysOpen
                if (sysOpen) {
                    emoOpen = false
                    onLoadSystemVoices()
                }
            },
        )
        if (sysOpen) {
            if (systemVoices.isEmpty()) {
                LiuliRowBase(minHeight = 0.dp, verticalPadding = 12.dp) {
                    Text("本机没有中文系统音色，去系统设置下载语音包", style = AppTypography.caption, color = colors.text.secondary)
                }
            } else {
                LiuliRowBase(
                    onClick = {
                        onUpdate { it.copy(voiceIdentifier = "") }
                        sysOpen = false
                        onPreview() // 试听默认音色
                    },
                    minHeight = 0.dp, verticalPadding = 12.dp,
                ) {
                    Text(CharacterVoiceText.SYSTEM_VOICE_DEFAULT, style = AppTypography.body, color = colors.text.primary, modifier = Modifier.weight(1f))
                    if (state.voiceIdentifier.isEmpty()) {
                        Icon(AppActionIcons.Check, contentDescription = null, tint = colors.accent.text)
                    }
                }
                val groups = listOf(
                    VoiceGender.FEMALE to "女声",
                    VoiceGender.MALE to "男声",
                    VoiceGender.UNKNOWN to "其他音色",
                )
                groups.forEach { (gender, groupTitle) ->
                    val inGroup = systemVoices.filter { it.gender == gender }
                    if (inGroup.isNotEmpty()) {
                        LiuliRowBase(minHeight = 0.dp, verticalPadding = 8.dp, divider = false) {
                            Text(groupTitle, style = AppTypography.caption, color = colors.text.secondary)
                        }
                        inGroup.forEach { v ->
                            LiuliRowBase(
                                onClick = {
                                    // 先写状态（保存落库读同一状态），再试听新选音色
                                    onUpdate { it.copy(voiceIdentifier = v.id) }
                                    sysOpen = false
                                    onPreview()
                                },
                                minHeight = 0.dp, verticalPadding = 12.dp,
                            ) {
                                Column(Modifier.weight(1f)) {
                                    Text(v.displayName, style = AppTypography.body, color = colors.text.primary)
                                    Text(systemVoiceQualityLabel(v.quality), style = AppTypography.caption, color = colors.text.secondary)
                                }
                                if (state.voiceIdentifier == v.id) {
                                    Spacer(Modifier.width(8.dp))
                                    Icon(AppActionIcons.Check, contentDescription = null, tint = colors.accent.text)
                                }
                            }
                        }
                    }
                }
            }
        }
        LiuliMenuRow(
            title = CharacterVoiceText.EMOTION_LABEL,
            value = emotionLabel(state.ttsEmotionRaw),
            options = EMOTION_OPTIONS.map { (raw, label) ->
                LiuliMenuEntry(label, selected = state.ttsEmotionRaw == raw) { onUpdate { it.copy(ttsEmotionRaw = raw) } }
            },
            expanded = emoOpen,
            onExpandedChange = { open ->
                emoOpen = open
                if (open) sysOpen = false
            },
        )
        LiuliSliderRow(
            title = CharacterVoiceText.SPEED_TITLE,
            valueLabel = CharacterVoiceText.speedValue(state.ttsSpeed),
            value = state.ttsSpeed.toFloat().coerceIn(0.5f, 2f),
            onValueChange = { f -> onUpdate { it.copy(ttsSpeed = snapTtsSpeed(f)) } },
            valueRange = 0.5f..2f,
            steps = 29, // 0.5..2.0 step 0.05 = 31 档（内部 29 点），对齐 iOS（同暖陶）
        )
        LiuliSliderRow(
            title = CharacterVoiceText.PITCH_TITLE,
            valueLabel = "${state.ttsPitch}",
            value = state.ttsPitch.toFloat().coerceIn(-12f, 12f),
            onValueChange = { f -> onUpdate { it.copy(ttsPitch = f.roundToInt()) } },
            valueRange = -12f..12f,
            steps = 23,
        )
        LiuliRowBase(minHeight = 0.dp, verticalPadding = 12.dp) {
            Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                LiuliButton(onClick = onPreview, style = LiuliButtonStyle.Glass, enabled = !previewBusy, modifier = Modifier.fillMaxWidth()) {
                    if (previewBusy) LiuliSpinner()
                    Text(CharacterVoiceText.PREVIEW)
                }
                previewError?.let { Text(it, style = AppTypography.caption, color = colors.status.onError) }
            }
        }
    }
}

/** 提示词模块组（§4.9·仅编辑）：角色专属开关立即落库（VM `setModuleOverride`）；开 → 编辑入口，关 → 副标「使用全局」。 */
@Composable
internal fun LiuliEditModulesGroup(
    hasOverride: Boolean,
    onSetOverride: (Boolean) -> Unit,
    onEditModules: () -> Unit,
    modifier: Modifier = Modifier,
) {
    LiuliGroup(
        modifier = modifier,
        header = stringResource(R.string.pm_title),
        footer = stringResource(R.string.pm_use_character_override_footer),
    ) {
        LiuliToggleRow(
            title = stringResource(R.string.pm_use_character_override),
            checked = hasOverride,
            onCheckedChange = onSetOverride,
            subtitle = if (!hasOverride) stringResource(R.string.pm_using_global) else null,
            divider = false,
        )
        if (hasOverride) {
            LiuliNavRow(stringResource(R.string.pm_edit_character_modules), onClick = onEditModules)
        }
    }
}

/** 见面回忆组（§4.9·仅编辑）：一行入口（文案读暖陶同一组常量 [CharacterEditText]）。 */
@Composable
internal fun LiuliEditMeetingsGroup(onOpenMeetings: () -> Unit, modifier: Modifier = Modifier) {
    LiuliGroup(modifier = modifier, header = CharacterEditText.MEETINGS_SECTION, footer = CharacterEditText.MEETINGS_FOOTER) {
        LiuliNavRow(CharacterEditText.MEETINGS_OPEN, onClick = onOpenMeetings, divider = false)
    }
}
