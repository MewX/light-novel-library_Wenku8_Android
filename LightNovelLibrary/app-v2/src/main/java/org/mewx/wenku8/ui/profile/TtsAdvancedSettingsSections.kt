package org.mewx.wenku8.ui.profile

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.os.SystemClock
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.HelpOutline
import androidx.compose.material.icons.outlined.AutoAwesome
import androidx.compose.material.icons.outlined.CheckCircle
import androidx.compose.material.icons.outlined.CleaningServices
import androidx.compose.material.icons.outlined.Close
import androidx.compose.material.icons.outlined.Cloud
import androidx.compose.material.icons.outlined.ContentCopy
import androidx.compose.material.icons.outlined.DataUsage
import androidx.compose.material.icons.outlined.Delete
import androidx.compose.material.icons.outlined.Key
import androidx.compose.material.icons.outlined.NetworkCheck
import androidx.compose.material.icons.outlined.RecordVoiceOver
import androidx.compose.material.icons.outlined.Translate
import androidx.compose.material.icons.outlined.Tune
import androidx.compose.material.icons.outlined.Wifi
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Slider
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.launch
import org.mewx.wenku8.api.Wenku8API
import org.mewx.wenku8.data.local.preferences.Wenku8UserPreferences
import org.mewx.wenku8.tts.LegadoHttpTtsImporter
import org.mewx.wenku8.tts.OkHttpTtsRemoteSynthesizer
import org.mewx.wenku8.tts.TtsBackendType
import org.mewx.wenku8.tts.TtsPronunciationRule
import org.mewx.wenku8.tts.TtsPronunciationRuleCodec
import org.mewx.wenku8.tts.TtsRemoteAudioSynthesizer
import org.mewx.wenku8.tts.TtsRemotePresets
import org.mewx.wenku8.tts.TtsRemoteProfile
import org.mewx.wenku8.tts.TtsRemoteProfileCodec
import org.mewx.wenku8.tts.TtsRemoteProviderType
import org.mewx.wenku8.tts.TtsRemoteUsageTracker
import org.mewx.wenku8.tts.TtsSecretStore
import org.mewx.wenku8.tts.TtsSpeechRole
import org.mewx.wenku8.tts.TtsSynthesisRequest
import org.mewx.wenku8.tts.TtsSynthesisResult
import org.mewx.wenku8.tts.TtsVoiceDescriptor
import org.mewx.wenku8.tts.TtsVoiceGender
import org.mewx.wenku8.ui.components.Wenku8ModalBottomSheet
import org.mewx.wenku8.ui.theme.einkHairlineBorder
import org.mewx.wenku8.util.AnalyticsTracker
import kotlin.math.roundToInt

/** Contextual help sheet topics opened strictly on-demand from `?` buttons or inline links (`#201`). */
internal enum class TtsHelpTopic {
    OVERVIEW_COMPARE,
    REMOTE_AZURE_F0,
    REMOTE_OPENAI,
    REMOTE_LEGADO,
    DUAL_VOICE_GENDER,
}

@Composable
private fun TtsSectionHelpButton(
    contentDescription: String,
    testTag: String,
    onClick: () -> Unit,
) {
    IconButton(
        onClick = onClick,
        modifier = Modifier
            .size(32.dp)
            .testTag(testTag),
    ) {
        Icon(
            imageVector = Icons.AutoMirrored.Outlined.HelpOutline,
            contentDescription = contentDescription,
            tint = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.size(18.dp),
        )
    }
}

/**
 * Backend selector card allowing users to choose between local Android system/offline TTS
 * engines and free/self-hosted remote HTTP AI speech synthesis (`#201`).
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun TtsBackendSelectorSection(
    activeBackend: TtsBackendType,
    onSelectBackend: (TtsBackendType) -> Unit,
    onOpenHelp: () -> Unit = {},
) {
    val isRemote = activeBackend == TtsBackendType.FREE_REMOTE_OR_SELF_HOSTED
    ProfileSegmentedListSection(
        title = "语音合成方式",
        headerTrailingContent = {
            TtsSectionHelpButton(
                contentDescription = "查看语音合成方式对比说明",
                testTag = TtsSettingsTestTags.HELP_BACKEND_OVERVIEW_BUTTON,
                onClick = onOpenHelp,
            )
        },
    ) {
        ProfileSegmentedSettingRow(
            index = 0,
            count = 1,
            icon = Icons.Outlined.Cloud,
            title = if (isRemote) "当前：远程 / 自建 AI 语音" else "当前：本机系统 / 开源离线引擎",
            subtitle = if (isRemote) {
                "支持 Kokoro-FastAPI、GPT-SoVITS、Azure F0 免费额度（每月 50 万字符）及纯声明式 HTTP 模板，自动预缓存后续 2 句并在断网时回退本机"
            } else {
                "直接使用手机已安装的 Google / VoxSherpa / SherpaTTS / 系统引擎，离线可用、零流量消耗"
            },
            bottomContent = {
                FlowRow(
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    FilterChip(
                        selected = !isRemote,
                        onClick = {
                            if (isRemote) {
                                AnalyticsTracker.logTtsSettingChange("backend_type", TtsBackendType.SYSTEM.name)
                                onSelectBackend(TtsBackendType.SYSTEM)
                            }
                        },
                        label = { Text("本机系统 / 离线引擎") },
                        modifier = Modifier.testTag(TtsSettingsTestTags.BACKEND_SYSTEM_CHIP),
                    )
                    FilterChip(
                        selected = isRemote,
                        onClick = {
                            if (!isRemote) {
                                AnalyticsTracker.logTtsSettingChange(
                                    "backend_type",
                                    TtsBackendType.FREE_REMOTE_OR_SELF_HOSTED.name,
                                )
                                onSelectBackend(TtsBackendType.FREE_REMOTE_OR_SELF_HOSTED)
                            }
                        },
                        label = { Text("免费远程 / 自建 AI 语音") },
                        modifier = Modifier.testTag(TtsSettingsTestTags.BACKEND_REMOTE_CHIP),
                    )
                }
            },
        )
    }
}

/**
 * Splits remote provider configuration into compact, independently scrollable [LazyListScope] items
 * so narrow / short viewports (and Compose UI scroll tests) can always bring every field, Keystore
 * button, and live connection verifier cleanly into view (`#201`).
 */
internal fun LazyListScope.ttsRemoteProviderConfigItems(
    preferences: Wenku8UserPreferences,
    secretStore: TtsSecretStore,
    secretRevision: Int,
    remoteSynthesizer: TtsRemoteAudioSynthesizer?,
    usageTracker: TtsRemoteUsageTracker,
    usageRevision: Int,
    onProfileChanged: (TtsRemoteProfile) -> Unit,
    onApplyCuteFemalePreset: (TtsRemoteProfile) -> Unit,
    onSecretMutated: () -> Unit,
    onUsageMutated: () -> Unit,
    onOpenHelpTopic: (TtsHelpTopic) -> Unit,
    onFeedback: (String) -> Unit,
) {
    item(key = "tts_remote_provider_presets") {
        TtsRemoteProviderTypeAndPresetsCard(
            preferences = preferences,
            onProfileChanged = onProfileChanged,
            onApplyCuteFemalePreset = onApplyCuteFemalePreset,
            onOpenHelpTopic = onOpenHelpTopic,
            onFeedback = onFeedback,
        )
    }
    item(key = "tts_remote_provider_fields") {
        TtsRemoteProviderFieldsCard(
            preferences = preferences,
            onProfileChanged = onProfileChanged,
            onFeedback = onFeedback,
        )
    }
    item(key = "tts_remote_provider_secret_and_test") {
        TtsRemoteSecretAndTestCard(
            preferences = preferences,
            secretStore = secretStore,
            secretRevision = secretRevision,
            remoteSynthesizer = remoteSynthesizer,
            onSecretMutated = onSecretMutated,
            onOpenHelpTopic = onOpenHelpTopic,
            onFeedback = onFeedback,
        )
    }
    item(key = "tts_remote_quota_and_wifi") {
        TtsRemoteQuotaAndWifiCard(
            preferences = preferences,
            usageTracker = usageTracker,
            usageRevision = usageRevision,
            onProfileChanged = onProfileChanged,
            onUsageMutated = onUsageMutated,
            onFeedback = onFeedback,
        )
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun TtsRemoteProviderTypeAndPresetsCard(
    preferences: Wenku8UserPreferences,
    onProfileChanged: (TtsRemoteProfile) -> Unit,
    onApplyCuteFemalePreset: (TtsRemoteProfile) -> Unit,
    onOpenHelpTopic: (TtsHelpTopic) -> Unit,
    onFeedback: (String) -> Unit,
) {
    val profile = remember(preferences.ttsRemoteProfileJson) {
        TtsRemoteProfileCodec.decode(preferences.ttsRemoteProfileJson)
    }
    val contextualHelpTopic = when (profile.providerType) {
        TtsRemoteProviderType.AZURE_SPEECH_F0 -> TtsHelpTopic.REMOTE_AZURE_F0
        TtsRemoteProviderType.OPENAI_COMPATIBLE -> TtsHelpTopic.REMOTE_OPENAI
        TtsRemoteProviderType.LEGADO_HTTP_TEMPLATE -> TtsHelpTopic.REMOTE_LEGADO
    }
    ProfileSegmentedListSection(
        title = "远程 / 自建 AI 语音服务",
        headerTrailingContent = {
            TtsSectionHelpButton(
                contentDescription = "查看当前远程服务配置说明",
                testTag = TtsSettingsTestTags.HELP_REMOTE_PROVIDER_BUTTON,
                onClick = { onOpenHelpTopic(contextualHelpTopic) },
            )
        },
    ) {
        ProfileSegmentedSettingRow(
            index = 0,
            count = 1,
            icon = Icons.Outlined.AutoAwesome,
            title = "服务类型与轻小说甜美女声预设",
            subtitle = "所有密钥仅保存在本机 Android Keystore 加密空间，不会写入备份或日志",
            bottomContent = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    FlowRow(
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalArrangement = Arrangement.spacedBy(6.dp),
                    ) {
                        FilterChip(
                            selected = profile.providerType == TtsRemoteProviderType.OPENAI_COMPATIBLE,
                            onClick = {
                                onProfileChanged(profile.copy(providerType = TtsRemoteProviderType.OPENAI_COMPATIBLE))
                            },
                            label = { Text("OpenAI 兼容") },
                            modifier = Modifier.testTag(TtsSettingsTestTags.REMOTE_PROVIDER_OPENAI_CHIP),
                        )
                        FilterChip(
                            selected = profile.providerType == TtsRemoteProviderType.AZURE_SPEECH_F0,
                            onClick = {
                                onProfileChanged(profile.copy(providerType = TtsRemoteProviderType.AZURE_SPEECH_F0))
                            },
                            label = { Text("Azure F0 免费额度") },
                            modifier = Modifier.testTag(TtsSettingsTestTags.REMOTE_PROVIDER_AZURE_CHIP),
                        )
                        FilterChip(
                            selected = profile.providerType == TtsRemoteProviderType.LEGADO_HTTP_TEMPLATE,
                            onClick = {
                                onProfileChanged(profile.copy(providerType = TtsRemoteProviderType.LEGADO_HTTP_TEMPLATE))
                            },
                            label = { Text("Legado HTTP 模板") },
                            modifier = Modifier.testTag(TtsSettingsTestTags.REMOTE_PROVIDER_LEGADO_CHIP),
                        )
                    }

                    Text(
                        text = "一键轻小说推荐预设",
                        style = MaterialTheme.typography.labelMedium,
                        color = MaterialTheme.colorScheme.primary,
                        fontWeight = FontWeight.SemiBold,
                    )
                    FlowRow(
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalArrangement = Arrangement.spacedBy(6.dp),
                    ) {
                        FilledTonalButton(
                            onClick = {
                                onApplyCuteFemalePreset(TtsRemotePresets.kokoroCuteFemalePreset())
                                onFeedback("已应用 Kokoro-FastAPI 甜美女声双音色预设（小伊旁白 + 小贝少女 + 云希男声）")
                            },
                            modifier = Modifier.testTag(TtsSettingsTestTags.REMOTE_PRESET_KOKORO_BUTTON),
                        ) {
                            Text("Kokoro 甜美女声")
                        }
                        FilledTonalButton(
                            onClick = {
                                val preset = if (preferences.appLanguage == Wenku8API.AppLanguage.TC) {
                                    TtsRemotePresets.azureF0TraditionalHsiaoChenPreset()
                                } else {
                                    TtsRemotePresets.azureF0CuteXiaoyiPreset()
                                }
                                onApplyCuteFemalePreset(preset)
                                onFeedback("已应用 Azure F0 甜美女声双音色预设，请补充您的免费订阅密钥")
                            },
                            modifier = Modifier.testTag(TtsSettingsTestTags.REMOTE_PRESET_AZURE_XIAOYI_BUTTON),
                        ) {
                            Text(
                                if (preferences.appLanguage == Wenku8API.AppLanguage.TC) {
                                    "Azure 曉臻甜美女聲"
                                } else {
                                    "Azure 晓伊甜美少女"
                                },
                            )
                        }
                        OutlinedButton(
                            onClick = {
                                onProfileChanged(TtsRemotePresets.gptSovitsSelfHostedPreset())
                                onFeedback("已切换至自建 GPT-SoVITS / CosyVoice OpenAI 兼容模板")
                            },
                        ) {
                            Text("GPT-SoVITS 自建")
                        }
                    }
                }
            },
        )
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun TtsRemoteProviderFieldsCard(
    preferences: Wenku8UserPreferences,
    onProfileChanged: (TtsRemoteProfile) -> Unit,
    onFeedback: (String) -> Unit,
) {
    val profile = remember(preferences.ttsRemoteProfileJson) {
        TtsRemoteProfileCodec.decode(preferences.ttsRemoteProfileJson)
    }
    var legadoJsonInput by rememberSaveable { mutableStateOf("") }

    ProfileSegmentedListSection(title = "接口与音色参数") {
        ProfileSegmentedSettingRow(
            index = 0,
            count = 1,
            icon = Icons.Outlined.Tune,
            title = when (profile.providerType) {
                TtsRemoteProviderType.OPENAI_COMPATIBLE -> "OpenAI 兼容接口参数"
                TtsRemoteProviderType.AZURE_SPEECH_F0 -> "Azure Speech F0 参数"
                TtsRemoteProviderType.LEGADO_HTTP_TEMPLATE -> "Legado 纯声明式 HTTP 模板"
            },
            subtitle = when (profile.providerType) {
                TtsRemoteProviderType.OPENAI_COMPATIBLE -> "兼容 Kokoro-FastAPI、GPT-SoVITS、CosyVoice、IndexTTS、Piper HTTP"
                TtsRemoteProviderType.AZURE_SPEECH_F0 -> "官方免费层 F0 每月 50 万 Neural 字符，支持情感风格与原生 SSML"
                TtsRemoteProviderType.LEGADO_HTTP_TEMPLATE -> "支持 {{speakText}} / {{speakTextUrlEncoded}} / {{speakTextJsonEscaped}} / {{speakSpeed}} / {{voice}}（为安全合规不执行 @js: 脚本）"
            },
            bottomContent = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    when (profile.providerType) {
                        TtsRemoteProviderType.OPENAI_COMPATIBLE -> {
                            OutlinedTextField(
                                value = profile.openAiBaseUrl,
                                onValueChange = { onProfileChanged(profile.copy(openAiBaseUrl = it)) },
                                label = { Text("接口 URL (POST /v1/audio/speech)") },
                                singleLine = true,
                                modifier = Modifier.fillMaxWidth(),
                            )
                            OutlinedTextField(
                                value = profile.openAiModel,
                                onValueChange = { onProfileChanged(profile.copy(openAiModel = it)) },
                                label = { Text("模型名称 (如 kokoro / gpt-sovits)") },
                                singleLine = true,
                                modifier = Modifier.fillMaxWidth(),
                            )
                            OutlinedTextField(
                                value = profile.openAiVoice,
                                onValueChange = { onProfileChanged(profile.copy(openAiVoice = it)) },
                                label = { Text("默认 / 旁白音色 ID (如 zf_xiaoyi)") },
                                singleLine = true,
                                modifier = Modifier.fillMaxWidth(),
                            )
                            OutlinedTextField(
                                value = profile.openAiDialogueFemaleVoice,
                                onValueChange = { onProfileChanged(profile.copy(openAiDialogueFemaleVoice = it)) },
                                label = { Text("女声对话音色 ID (如 zf_xiaobei)") },
                                singleLine = true,
                                modifier = Modifier.fillMaxWidth(),
                            )
                            OutlinedTextField(
                                value = profile.openAiDialogueMaleVoice,
                                onValueChange = { onProfileChanged(profile.copy(openAiDialogueMaleVoice = it)) },
                                label = { Text("男声对话音色 ID (如 zm_yunxi)") },
                                singleLine = true,
                                modifier = Modifier.fillMaxWidth(),
                            )
                        }

                        TtsRemoteProviderType.AZURE_SPEECH_F0 -> {
                            OutlinedTextField(
                                value = profile.azureRegion,
                                onValueChange = { onProfileChanged(profile.copy(azureRegion = it)) },
                                label = { Text("Azure 区域代码 (如 eastasia / japaneast / westus)") },
                                singleLine = true,
                                modifier = Modifier.fillMaxWidth(),
                            )
                            val styles = listOf(
                                "cheerful" to "欢快甜美 (cheerful)",
                                "chat" to "自然对话 (chat)",
                                "affectionate" to "温柔亲切 (affectionate)",
                                "general" to "标准默认 (general)",
                            )
                            FlowRow(
                                horizontalArrangement = Arrangement.spacedBy(6.dp),
                                verticalArrangement = Arrangement.spacedBy(6.dp),
                            ) {
                                styles.forEach { (styleCode, label) ->
                                    FilterChip(
                                        selected = profile.azureStyle.equals(styleCode, ignoreCase = true),
                                        onClick = { onProfileChanged(profile.copy(azureStyle = styleCode)) },
                                        label = { Text(label) },
                                    )
                                }
                            }
                            OutlinedTextField(
                                value = profile.azureVoiceName,
                                onValueChange = { onProfileChanged(profile.copy(azureVoiceName = it)) },
                                label = { Text("旁白音色 (如 zh-CN-XiaoxiaoNeural)") },
                                singleLine = true,
                                modifier = Modifier.fillMaxWidth(),
                            )
                            OutlinedTextField(
                                value = profile.azureDialogueFemaleVoice,
                                onValueChange = { onProfileChanged(profile.copy(azureDialogueFemaleVoice = it)) },
                                label = { Text("甜美女声对话 (如 zh-CN-XiaoyiNeural)") },
                                singleLine = true,
                                modifier = Modifier.fillMaxWidth(),
                            )
                            OutlinedTextField(
                                value = profile.azureDialogueMaleVoice,
                                onValueChange = { onProfileChanged(profile.copy(azureDialogueMaleVoice = it)) },
                                label = { Text("男声对话 (如 zh-CN-YunxiNeural)") },
                                singleLine = true,
                                modifier = Modifier.fillMaxWidth(),
                            )
                        }

                        TtsRemoteProviderType.LEGADO_HTTP_TEMPLATE -> {
                            OutlinedTextField(
                                value = legadoJsonInput,
                                onValueChange = { legadoJsonInput = it },
                                label = { Text("粘贴 Legado HttpTTS JSON（一键安全导入）") },
                                minLines = 2,
                                maxLines = 4,
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .testTag(TtsSettingsTestTags.REMOTE_LEGADO_JSON_FIELD),
                            )
                            Row(
                                horizontalArrangement = Arrangement.spacedBy(8.dp),
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                FilledTonalButton(
                                    enabled = legadoJsonInput.isNotBlank(),
                                    onClick = {
                                        val parsed = LegadoHttpTtsImporter.parseSafeProfile(
                                            rawJson = legadoJsonInput,
                                            baseProfile = profile,
                                        )
                                        if (parsed.profile != null) {
                                            onProfileChanged(parsed.profile)
                                            legadoJsonInput = ""
                                            onFeedback("已安全导入 Legado HTTP 语音模板：${parsed.profile.displayName}")
                                        } else {
                                            onFeedback(parsed.errorMessage ?: "模板校验未通过")
                                        }
                                    },
                                    modifier = Modifier.testTag(TtsSettingsTestTags.REMOTE_LEGADO_IMPORT_BUTTON),
                                ) {
                                    Text("安全导入模板")
                                }
                            }
                            OutlinedTextField(
                                value = profile.legadoUrlTemplate,
                                onValueChange = { onProfileChanged(profile.copy(legadoUrlTemplate = it)) },
                                label = { Text("请求 URL 模板") },
                                singleLine = true,
                                modifier = Modifier.fillMaxWidth(),
                            )
                            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                listOf("GET", "POST").forEach { method ->
                                    FilterChip(
                                        selected = profile.legadoMethod.equals(method, ignoreCase = true),
                                        onClick = { onProfileChanged(profile.copy(legadoMethod = method)) },
                                        label = { Text(method) },
                                    )
                                }
                            }
                            if (profile.legadoMethod.equals("POST", ignoreCase = true)) {
                                OutlinedTextField(
                                    value = profile.legadoBodyTemplate,
                                    onValueChange = { onProfileChanged(profile.copy(legadoBodyTemplate = it)) },
                                    label = { Text("POST Body 模板（如 {\"text\":\"{{speakTextJsonEscaped}}\"}）") },
                                    minLines = 2,
                                    maxLines = 4,
                                    modifier = Modifier.fillMaxWidth(),
                                )
                            }
                            OutlinedTextField(
                                value = profile.legadoVoice,
                                onValueChange = { onProfileChanged(profile.copy(legadoVoice = it)) },
                                label = { Text("模板 {{voice}} 参数（可选）") },
                                singleLine = true,
                                modifier = Modifier.fillMaxWidth(),
                            )
                        }
                    }
                }
            },
        )
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun TtsRemoteSecretAndTestCard(
    preferences: Wenku8UserPreferences,
    secretStore: TtsSecretStore,
    secretRevision: Int,
    remoteSynthesizer: TtsRemoteAudioSynthesizer?,
    onSecretMutated: () -> Unit,
    onOpenHelpTopic: (TtsHelpTopic) -> Unit,
    onFeedback: (String) -> Unit,
) {
    val profile = remember(preferences.ttsRemoteProfileJson) {
        TtsRemoteProfileCodec.decode(preferences.ttsRemoteProfileJson)
    }
    val scope = rememberCoroutineScope()

    val secretKeyId = when (profile.providerType) {
        TtsRemoteProviderType.OPENAI_COMPATIBLE -> TtsSecretStore.KEY_OPENAI_API_KEY
        TtsRemoteProviderType.AZURE_SPEECH_F0 -> TtsSecretStore.KEY_AZURE_SUBSCRIPTION_KEY
        TtsRemoteProviderType.LEGADO_HTTP_TEMPLATE -> TtsSecretStore.KEY_LEGADO_AUTH_HEADER
    }
    val hasSavedSecret = remember(secretKeyId, secretRevision) {
        secretStore.hasSecret(secretKeyId)
    }
    var pendingSecretInput by remember(secretKeyId, secretRevision) { mutableStateOf("") }
    var isTestingConnection by remember { mutableStateOf(false) }
    var testResultMessage by remember(profile.providerType, secretRevision) { mutableStateOf<String?>(null) }

    ProfileSegmentedListSection(title = "本机 Keystore 密钥与连接测试") {
        ProfileSegmentedSettingRow(
            index = 0,
            count = 1,
            icon = Icons.Outlined.Key,
            title = when (profile.providerType) {
                TtsRemoteProviderType.OPENAI_COMPATIBLE -> "API 密钥（可选 · Keystore 加密）"
                TtsRemoteProviderType.AZURE_SPEECH_F0 -> "Azure 订阅密钥（必填 · Keystore 加密）"
                TtsRemoteProviderType.LEGADO_HTTP_TEMPLATE -> "Authorization 请求头（可选 · Keystore 加密）"
            },
            subtitle = if (hasSavedSecret) {
                "已使用本机 Android Keystore AES-GCM 安全加密存储，重启后保持有效"
            } else {
                "尚未保存密钥（本地局域网无鉴权自建服务可留空）"
            },
            bottomContent = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        modifier = Modifier.fillMaxWidth(),
                    ) {
                        Text(
                            text = if (hasSavedSecret) "密钥状态：已加密保存" else "密钥状态：未配置",
                            style = MaterialTheme.typography.labelMedium,
                            color = if (hasSavedSecret) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier
                                .weight(1f)
                                .testTag(TtsSettingsTestTags.REMOTE_API_KEY_STATUS),
                        )
                        if (profile.providerType == TtsRemoteProviderType.AZURE_SPEECH_F0 && !hasSavedSecret) {
                            TextButton(
                                onClick = { onOpenHelpTopic(TtsHelpTopic.REMOTE_AZURE_F0) },
                                modifier = Modifier.testTag(TtsSettingsTestTags.REMOTE_AZURE_GET_KEY_HELP_BUTTON),
                            ) {
                                Text("如何免费获取密钥？")
                            }
                        }
                    }
                    @Suppress("DEPRECATION")
                    OutlinedTextField(
                        value = pendingSecretInput,
                        onValueChange = { pendingSecretInput = it },
                        label = {
                            Text(
                                if (hasSavedSecret) "输入新密钥以覆盖" else "粘贴密钥 / Bearer Token",
                            )
                        },
                        singleLine = true,
                        visualTransformation = PasswordVisualTransformation(),
                        modifier = Modifier
                            .fillMaxWidth()
                            .testTag(TtsSettingsTestTags.REMOTE_API_KEY_FIELD),
                    )
                    FlowRow(
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalArrangement = Arrangement.spacedBy(6.dp),
                    ) {
                        FilledTonalButton(
                            enabled = pendingSecretInput.trim().isNotEmpty(),
                            onClick = {
                                val trimmedSecret = pendingSecretInput.trim()
                                val validationError = OkHttpTtsRemoteSynthesizer.validateSecretHeaderValue(
                                    providerType = profile.providerType,
                                    rawValue = trimmedSecret,
                                )
                                if (validationError != null) {
                                    testResultMessage = validationError
                                    onFeedback(validationError)
                                } else {
                                    secretStore.putSecret(secretKeyId, trimmedSecret)
                                    pendingSecretInput = ""
                                    onSecretMutated()
                                    onFeedback("密钥已安全加密保存至本机 Keystore")
                                }
                            },
                            modifier = Modifier.testTag(TtsSettingsTestTags.REMOTE_API_KEY_SAVE_BUTTON),
                        ) {
                            Text("加密保存密钥")
                        }
                        if (hasSavedSecret) {
                            OutlinedButton(
                                onClick = {
                                    secretStore.clearSecret(secretKeyId)
                                    onSecretMutated()
                                    onFeedback("已从本机 Keystore 清除该密钥")
                                },
                                modifier = Modifier.testTag(TtsSettingsTestTags.REMOTE_API_KEY_CLEAR_BUTTON),
                            ) {
                                Text("清除密钥")
                            }
                        }
                        if (remoteSynthesizer != null) {
                            Button(
                                enabled = !isTestingConnection,
                                onClick = {
                                    isTestingConnection = true
                                    testResultMessage = null
                                    scope.launch {
                                        val startMs = SystemClock.elapsedRealtime()
                                        val result = remoteSynthesizer.synthesize(
                                            TtsSynthesisRequest(
                                                text = "轻小说语音连接测试成功。",
                                                voiceName = profile.activeDefaultVoice,
                                                speechRate = preferences.ttsSpeechRate,
                                                pitch = preferences.ttsPitch,
                                                speechRole = TtsSpeechRole.NARRATION,
                                                appLanguage = preferences.appLanguage,
                                                profile = profile,
                                            ),
                                        )
                                        val latencyMs = (SystemClock.elapsedRealtime() - startMs).coerceAtLeast(1L)
                                        isTestingConnection = false
                                        testResultMessage = when (result) {
                                            is TtsSynthesisResult.Success -> {
                                                val kb = (result.audioBytes.size / 1024f)
                                                "连接成功！返回 ${String.format("%.1f", kb)} KB ${result.fileExtension.uppercase()} 音频（耗时 ${latencyMs} ms）"
                                            }
                                            is TtsSynthesisResult.Failure -> "连接失败：${result.reason}"
                                        }
                                    }
                                },
                                modifier = Modifier.testTag(TtsSettingsTestTags.REMOTE_TEST_CONNECTION_BUTTON),
                            ) {
                                if (isTestingConnection) {
                                    CircularProgressIndicator(
                                        strokeWidth = 2.dp,
                                        modifier = Modifier.size(16.dp),
                                    )
                                    Spacer(modifier = Modifier.width(6.dp))
                                    Text("正在测试…")
                                } else {
                                    Icon(
                                        imageVector = Icons.Outlined.NetworkCheck,
                                        contentDescription = null,
                                        modifier = Modifier.size(18.dp),
                                    )
                                    Spacer(modifier = Modifier.width(6.dp))
                                    Text("测试连接与音频流")
                                }
                            }
                        }
                    }
                    testResultMessage?.let { msg ->
                        Text(
                            text = msg,
                            style = MaterialTheme.typography.bodySmall,
                            color = if (msg.startsWith("连接成功")) {
                                MaterialTheme.colorScheme.primary
                            } else {
                                MaterialTheme.colorScheme.error
                            },
                            modifier = Modifier.testTag(TtsSettingsTestTags.REMOTE_TEST_RESULT_TEXT),
                        )
                    }
                }
            },
        )
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun TtsRemoteQuotaAndWifiCard(
    preferences: Wenku8UserPreferences,
    usageTracker: TtsRemoteUsageTracker,
    usageRevision: Int,
    onProfileChanged: (TtsRemoteProfile) -> Unit,
    onUsageMutated: () -> Unit,
    onFeedback: (String) -> Unit,
) {
    val profile = remember(preferences.ttsRemoteProfileJson) {
        TtsRemoteProfileCodec.decode(preferences.ttsRemoteProfileJson)
    }
    val monthlyChars = remember(profile.providerType, usageRevision) {
        usageTracker.getMonthlyChars(profile.providerType)
    }
    val softLimit = profile.monthlyCharSoftLimit.coerceAtLeast(0)
    val quotaSummary = if (softLimit > 0) {
        "本月已合成 $monthlyChars / $softLimit 字符（已缓存段落复听不扣额度）"
    } else {
        "本月已合成 $monthlyChars 字符（未设置客户端软上限）"
    }

    ProfileSegmentedListSection(title = "额度保护与网络策略") {
        ProfileSegmentedSettingRow(
            index = 0,
            count = 2,
            icon = Icons.Outlined.DataUsage,
            title = "本月免费额度软上限保护",
            subtitle = "达到软上限后不再发起远程请求，自动回退本机引擎续播（配合 64 MB 磁盘缓存节省重复消耗）",
            bottomContent = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text(
                        text = quotaSummary,
                        style = MaterialTheme.typography.labelMedium,
                        color = if (softLimit > 0 && monthlyChars >= softLimit) {
                            MaterialTheme.colorScheme.error
                        } else {
                            MaterialTheme.colorScheme.primary
                        },
                        modifier = Modifier.testTag(TtsSettingsTestTags.REMOTE_QUOTA_STATUS_TEXT),
                    )
                    val limitOptions = listOf(
                        0 to "不限",
                        100_000 to "10 万字符",
                        TtsRemoteProfile.DEFAULT_AZURE_F0_MONTHLY_SOFT_LIMIT to "45 万字符（F0 推荐）",
                    )
                    FlowRow(
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalArrangement = Arrangement.spacedBy(6.dp),
                    ) {
                        limitOptions.forEach { (limitValue, label) ->
                            FilterChip(
                                selected = softLimit == limitValue,
                                onClick = {
                                    onProfileChanged(profile.copy(monthlyCharSoftLimit = limitValue))
                                },
                                label = { Text(label) },
                                modifier = Modifier.testTag("${TtsSettingsTestTags.REMOTE_QUOTA_LIMIT_PREFIX}$limitValue"),
                            )
                        }
                        TextButton(
                            onClick = {
                                usageTracker.resetMonth(profile.providerType)
                                onUsageMutated()
                                onFeedback("已重置本月本地合成字符统计")
                            },
                            modifier = Modifier.testTag(TtsSettingsTestTags.REMOTE_QUOTA_RESET_BUTTON),
                        ) {
                            Text("重置本月计数")
                        }
                    }
                }
            },
        )
        ProfileSegmentedSwitchRow(
            index = 1,
            count = 2,
            icon = Icons.Outlined.Wifi,
            title = "仅 Wi-Fi 使用远程语音",
            subtitle = "蜂窝移动网络下自动跳过远程请求并回退本机离线引擎，避免消耗流量与额度",
            checked = profile.wifiOnlyEnabled,
            onCheckedChange = { enabled ->
                AnalyticsTracker.logTtsSettingChange("remote_wifi_only", enabled.toString())
                onProfileChanged(profile.copy(wifiOnlyEnabled = enabled))
            },
            switchTestTag = TtsSettingsTestTags.REMOTE_WIFI_ONLY_SWITCH,
        )
    }
}

/**
 * Light-novel dual-voice (narration vs. dialogue) & speaker gender recognition controls (`#201`).
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun TtsDualVoiceAndGenderSection(
    preferences: Wenku8UserPreferences,
    availableVoices: List<TtsVoiceDescriptor>,
    ttsPreferencesActions: TtsPreferencesActions,
    onOpenHelp: () -> Unit = {},
    onFeedback: (String) -> Unit,
) {
    val femaleVoices = remember(availableVoices) {
        availableVoices
            .filter { it.gender == TtsVoiceGender.FEMALE && (it.isChinese || availableVoices.none { v -> v.isChinese }) }
            .sortedWith(compareBy<TtsVoiceDescriptor>({ if (it.isCuteFemaleStyle) 0 else 1 }, { -it.qualityScore }))
    }
    val maleVoices = remember(availableVoices) {
        availableVoices
            .filter { it.gender == TtsVoiceGender.MALE && (it.isChinese || availableVoices.none { v -> v.isChinese }) }
            .sortedByDescending { it.qualityScore }
    }
    val rowCount = if (preferences.ttsDualVoiceEnabled) 5 else 2

    ProfileSegmentedListSection(
        title = "轻小说「旁白 / 对话」与男女声识别",
        headerTrailingContent = {
            TtsSectionHelpButton(
                contentDescription = "查看旁白与对话分流及男女声识别说明",
                testTag = TtsSettingsTestTags.HELP_DUAL_VOICE_BUTTON,
                onClick = onOpenHelp,
            )
        },
    ) {
        ProfileSegmentedSwitchRow(
            index = 0,
            count = rowCount,
            icon = Icons.Outlined.RecordVoiceOver,
            title = "旁白 / 对话分流朗读",
            subtitle = "自动识别轻小说「…」/『…』/“…”对话，与旁白分开切换音色或语调",
            checked = preferences.ttsDualVoiceEnabled,
            onCheckedChange = { enabled ->
                AnalyticsTracker.logTtsSettingChange("dual_voice", enabled.toString())
                ttsPreferencesActions.onDualVoiceChanged(enabled)
            },
            switchTestTag = TtsSettingsTestTags.DUAL_VOICE_SWITCH,
        )

        ProfileSegmentedSettingRow(
            index = 1,
            count = rowCount,
            icon = Icons.Outlined.AutoAwesome,
            title = "一键配置轻小说甜美女声搭配",
            subtitle = "自动优选甜美女声担当少女对话、自然声线担当旁白，并开启男女角色识别",
            trailingContent = {
                FilledTonalButton(
                    onClick = {
                        ttsPreferencesActions.onDualVoiceChanged(true)
                        ttsPreferencesActions.onDialogueGenderDetectionChanged(true)
                        val bestCuteFemale = femaleVoices.firstOrNull()
                        val bestMale = maleVoices.firstOrNull()
                        if (bestCuteFemale != null) {
                            ttsPreferencesActions.onDialogueFemaleVoiceChanged(bestCuteFemale.name)
                        }
                        if (bestMale != null) {
                            ttsPreferencesActions.onDialogueMaleVoiceChanged(bestMale.name)
                        }
                        if (bestCuteFemale == null || femaleVoices.size <= 1) {
                            ttsPreferencesActions.onDialogueFemalePitchBoostChanged(0.10f)
                        }
                        AnalyticsTracker.logTtsSettingChange("cute_female_preset", "applied")
                        onFeedback(
                            if (bestCuteFemale != null) {
                                "已为你搭配甜美女声对话（${bestCuteFemale.displayLabel}）与自动男女声识别"
                            } else {
                                "已开启旁白/对话分流与甜美女声语调微调（+10%），安装 VoxSherpa 或配置 Azure/Kokoro 效果更佳"
                            },
                        )
                    },
                    modifier = Modifier.testTag(TtsSettingsTestTags.CUTE_FEMALE_RECOMMEND_BUTTON),
                ) {
                    Text("一键搭配")
                }
            },
        )

        if (preferences.ttsDualVoiceEnabled) {
            ProfileSegmentedSwitchRow(
                index = 2,
                count = rowCount,
                icon = Icons.Outlined.CheckCircle,
                title = "自动识别对话男女角色（实验性）",
                subtitle = "按上下文主语提示（她/少女/学姐 vs 他/少年/大叔）切换男女声；无主语连说对话默认走女声，若觉得误判干扰可随时关闭",
                checked = preferences.ttsDialogueGenderDetectionEnabled,
                onCheckedChange = { enabled ->
                    AnalyticsTracker.logTtsSettingChange("dialogue_gender_detect", enabled.toString())
                    ttsPreferencesActions.onDialogueGenderDetectionChanged(enabled)
                },
                switchTestTag = TtsSettingsTestTags.DIALOGUE_GENDER_DETECT_SWITCH,
            )

            ProfileSegmentedSettingRow(
                index = 3,
                count = rowCount,
                icon = Icons.Outlined.Tune,
                title = "对话女声 / 男声音色指定",
                subtitle = "留空则按语音引擎自动识别结果智能挑选（优先甜美女声 / 少年男声）",
                bottomContent = {
                    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        Text(
                            text = "女声对话音色",
                            style = MaterialTheme.typography.labelMedium,
                            color = MaterialTheme.colorScheme.primary,
                        )
                        FlowRow(
                            horizontalArrangement = Arrangement.spacedBy(6.dp),
                            verticalArrangement = Arrangement.spacedBy(6.dp),
                        ) {
                            FilterChip(
                                selected = preferences.ttsDialogueFemaleVoiceName.isBlank(),
                                onClick = { ttsPreferencesActions.onDialogueFemaleVoiceChanged("") },
                                label = { Text("自动优选女声") },
                            )
                            femaleVoices.take(6).forEach { voice ->
                                FilterChip(
                                    selected = preferences.ttsDialogueFemaleVoiceName == voice.name,
                                    onClick = { ttsPreferencesActions.onDialogueFemaleVoiceChanged(voice.name) },
                                    label = {
                                        Text(
                                            text = voice.displayLabel,
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis,
                                        )
                                    },
                                )
                            }
                        }

                        if (preferences.ttsDialogueGenderDetectionEnabled) {
                            Text(
                                text = "男声对话音色",
                                style = MaterialTheme.typography.labelMedium,
                                color = MaterialTheme.colorScheme.primary,
                            )
                            FlowRow(
                                horizontalArrangement = Arrangement.spacedBy(6.dp),
                                verticalArrangement = Arrangement.spacedBy(6.dp),
                            ) {
                                FilterChip(
                                    selected = preferences.ttsDialogueMaleVoiceName.isBlank(),
                                    onClick = { ttsPreferencesActions.onDialogueMaleVoiceChanged("") },
                                    label = { Text("自动优选男声") },
                                )
                                maleVoices.take(6).forEach { voice ->
                                    FilterChip(
                                        selected = preferences.ttsDialogueMaleVoiceName == voice.name,
                                        onClick = { ttsPreferencesActions.onDialogueMaleVoiceChanged(voice.name) },
                                        label = {
                                            Text(
                                                text = voice.displayLabel,
                                                maxLines = 1,
                                                overflow = TextOverflow.Ellipsis,
                                            )
                                        },
                                    )
                                }
                            }
                        }
                    }
                },
            )

            val boostPercent = (preferences.ttsDialogueFemalePitchBoost * 100f).roundToInt()
            ProfileSegmentedSettingRow(
                index = 4,
                count = rowCount,
                icon = Icons.Outlined.AutoAwesome,
                title = "甜美女声语调微调：+${boostPercent}%",
                subtitle = "当仅使用单音色引擎或希望少女对话更清甜明亮时，自动轻微提升女声对话音调",
                bottomContent = {
                    @Suppress("DEPRECATION")
                    Slider(
                        value = preferences.ttsDialogueFemalePitchBoost,
                        onValueChange = { raw ->
                            val snapped = (raw * 50f).roundToInt() / 50f
                            ttsPreferencesActions.onDialogueFemalePitchBoostChanged(snapped)
                        },
                        valueRange = Wenku8UserPreferences.MIN_TTS_DIALOGUE_FEMALE_PITCH_BOOST..Wenku8UserPreferences.MAX_TTS_DIALOGUE_FEMALE_PITCH_BOOST,
                        modifier = Modifier
                            .fillMaxWidth()
                            .testTag(TtsSettingsTestTags.FEMALE_PITCH_BOOST_SLIDER),
                    )
                },
            )
        }
    }
}

/**
 * Light-novel text cleaning & pronunciation replacement dictionary entry section (`#201`).
 */
@Composable
internal fun TtsTextCleaningAndDictionarySection(
    preferences: Wenku8UserPreferences,
    onTextCleaningChanged: (Boolean) -> Unit,
    onOpenDictionarySheet: () -> Unit,
) {
    val rules = remember(preferences.ttsPronunciationRulesJson) {
        TtsPronunciationRuleCodec.decode(preferences.ttsPronunciationRulesJson)
    }
    val enabledCount = remember(rules) { rules.count { it.enabled } }

    ProfileSegmentedListSection(title = "轻小说文本清洗与发音词典") {
        ProfileSegmentedSwitchRow(
            index = 0,
            count = 2,
            icon = Icons.Outlined.CleaningServices,
            title = "轻小说装饰符与空行清洗",
            subtitle = "自动跳过 ——— / *** / ◇ 等分隔线，规范化省略号与书名号，避免机械念出标点",
            checked = preferences.ttsTextCleaningEnabled,
            onCheckedChange = { enabled ->
                AnalyticsTracker.logTtsSettingChange("text_cleaning", enabled.toString())
                onTextCleaningChanged(enabled)
            },
            switchTestTag = TtsSettingsTestTags.TEXT_CLEANING_SWITCH,
        )
        ProfileSegmentedSettingRow(
            index = 1,
            count = 2,
            icon = Icons.Outlined.Translate,
            title = "发音替换词典（共 ${rules.size} 条 / 启用 $enabledCount 条）",
            subtitle = "自定义轻小说多音字、外来人名与正则纠音规则，支持 JSON 导入导出",
            onClick = onOpenDictionarySheet,
            modifier = Modifier.testTag(TtsSettingsTestTags.PRONUNCIATION_DICT_ROW),
        )
    }
}

/**
 * Modal bottom sheet for managing global & per-book TTS pronunciation replacement rules (`#201`).
 */
@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
@Composable
internal fun TtsPronunciationDictionarySheet(
    rules: List<TtsPronunciationRule>,
    onRulesChanged: (List<TtsPronunciationRule>) -> Unit,
    onDismiss: () -> Unit,
    onFeedback: (String) -> Unit,
) {
    val context = LocalContext.current
    var newPattern by remember { mutableStateOf("") }
    var newReplacement by remember { mutableStateOf("") }
    var newIsRegex by remember { mutableStateOf(false) }
    var importJsonText by remember { mutableStateOf("") }
    var showImportExport by remember { mutableStateOf(false) }

    Wenku8ModalBottomSheet(
        onDismissRequest = onDismiss,
        modifier = Modifier.testTag(TtsSettingsTestTags.PRONUNCIATION_DICT_SHEET),
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .heightIn(max = 620.dp)
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 20.dp)
                .padding(bottom = 24.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                modifier = Modifier.fillMaxWidth(),
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = "发音替换词典",
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.SemiBold,
                    )
                    Text(
                        text = "可在阅读器中长按任意段落快速添加，或在此统一管理全部规则",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
                IconButton(onClick = onDismiss) {
                    Icon(Icons.Outlined.Close, contentDescription = "关闭")
                }
            }

            // Quick add form
            Surface(
                shape = MaterialTheme.shapes.medium,
                color = MaterialTheme.colorScheme.surfaceContainerLow,
                modifier = Modifier
                    .fillMaxWidth()
                    .einkHairlineBorder(MaterialTheme.shapes.medium),
            ) {
                Column(
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                    modifier = Modifier.padding(12.dp),
                ) {
                    OutlinedTextField(
                        value = newPattern,
                        onValueChange = { newPattern = it },
                        label = { Text("原词 / 正则表达式") },
                        singleLine = true,
                        modifier = Modifier
                            .fillMaxWidth()
                            .testTag(TtsSettingsTestTags.PRONUNCIATION_ADD_PATTERN_FIELD),
                    )
                    OutlinedTextField(
                        value = newReplacement,
                        onValueChange = { newReplacement = it },
                        label = { Text("改读为") },
                        singleLine = true,
                        modifier = Modifier
                            .fillMaxWidth()
                            .testTag(TtsSettingsTestTags.PRONUNCIATION_ADD_REPLACEMENT_FIELD),
                    )
                    FlowRow(
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalArrangement = Arrangement.spacedBy(6.dp),
                    ) {
                        FilterChip(
                            selected = newIsRegex,
                            onClick = { newIsRegex = !newIsRegex },
                            label = { Text("正则模式") },
                        )
                        Button(
                            enabled = newPattern.trim().isNotEmpty() && newReplacement.trim().isNotEmpty(),
                            onClick = {
                                val rule = TtsPronunciationRule(
                                    id = "rule_${System.currentTimeMillis()}_${rules.size}",
                                    pattern = newPattern.trim(),
                                    replacement = newReplacement.trim(),
                                    isRegex = newIsRegex,
                                    enabled = true,
                                    bookAid = 0,
                                )
                                onRulesChanged(rules + rule)
                                newPattern = ""
                                newReplacement = ""
                                newIsRegex = false
                                onFeedback("已添加发音替换规则：${rule.pattern} → ${rule.replacement}")
                            },
                            modifier = Modifier.testTag(TtsSettingsTestTags.PRONUNCIATION_ADD_SUBMIT_BUTTON),
                        ) {
                            Text("添加规则")
                        }
                        FilledTonalButton(
                            onClick = {
                                val existingPatterns = rules.mapTo(HashSet()) { it.pattern to it.bookAid }
                                val toAppend = TtsPronunciationRuleCodec.lightNovelStarterPresets()
                                    .filter { (it.pattern to it.bookAid) !in existingPatterns }
                                if (toAppend.isNotEmpty()) {
                                    onRulesChanged(rules + toAppend)
                                    onFeedback("已载入 ${toAppend.size} 条轻小说常用纠音预设")
                                } else {
                                    onFeedback("常用轻小说纠音预设已在词典中")
                                }
                            },
                            modifier = Modifier.testTag(TtsSettingsTestTags.PRONUNCIATION_LOAD_PRESETS_BUTTON),
                        ) {
                            Text("载入轻小说预设")
                        }
                    }
                }
            }

            // Existing rules list
            if (rules.isEmpty()) {
                Text(
                    text = "暂无发音替换规则，可点击上方「载入轻小说预设」或在阅读器长按段落添加。",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            } else {
                rules.forEachIndexed { idx, rule ->
                    if (idx > 0) {
                        HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.5f))
                    }
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        modifier = Modifier.fillMaxWidth(),
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = "${rule.pattern}  →  ${rule.replacement}",
                                style = MaterialTheme.typography.bodyMedium,
                                fontWeight = FontWeight.Medium,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                            val scopeLabel = if (rule.bookAid > 0) {
                                "仅书 #${rule.bookAid}${if (rule.note.isNotBlank()) " · ${rule.note}" else ""}"
                            } else {
                                "全局规则"
                            }
                            Text(
                                text = if (rule.isRegex) "$scopeLabel · 正则" else scopeLabel,
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                        Switch(
                            checked = rule.enabled,
                            onCheckedChange = { checked ->
                                onRulesChanged(
                                    rules.map { if (it.id == rule.id) it.copy(enabled = checked) else it },
                                )
                            },
                        )
                        IconButton(
                            onClick = { onRulesChanged(rules.filterNot { it.id == rule.id }) },
                        ) {
                            Icon(Icons.Outlined.Delete, contentDescription = "删除规则")
                        }
                    }
                }
            }

            // Optional JSON export / import
            Row(
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                modifier = Modifier.fillMaxWidth(),
            ) {
                OutlinedButton(
                    onClick = {
                        val json = TtsPronunciationRuleCodec.encode(rules)
                        runCatching {
                            val cm = context.getSystemService(Context.CLIPBOARD_SERVICE) as? ClipboardManager
                            cm?.setPrimaryClip(ClipData.newPlainText("Wenku8 TTS Dictionary", json))
                        }
                        onFeedback("已复制 ${rules.size} 条词典规则 JSON 到剪贴板")
                    },
                ) {
                    Icon(Icons.Outlined.ContentCopy, contentDescription = null, modifier = Modifier.size(16.dp))
                    Spacer(modifier = Modifier.width(6.dp))
                    Text("复制 JSON")
                }
                TextButton(onClick = { showImportExport = !showImportExport }) {
                    Text(if (showImportExport) "收起导入" else "从 JSON 导入")
                }
            }

            if (showImportExport) {
                OutlinedTextField(
                    value = importJsonText,
                    onValueChange = { importJsonText = it },
                    label = { Text("粘贴词典 JSON 数组") },
                    minLines = 2,
                    maxLines = 4,
                    modifier = Modifier.fillMaxWidth(),
                )
                FilledTonalButton(
                    enabled = importJsonText.isNotBlank(),
                    onClick = {
                        val imported = TtsPronunciationRuleCodec.decode(importJsonText)
                        if (imported.isEmpty()) {
                            onFeedback("JSON 未解析出有效规则，请检查格式")
                        } else {
                            val existingIds = rules.mapTo(HashSet()) { it.id }
                            val merged = rules + imported.filter { it.id !in existingIds }
                            onRulesChanged(merged)
                            importJsonText = ""
                            showImportExport = false
                            onFeedback("已导入 ${imported.size} 条词典规则")
                        }
                    },
                ) {
                    Text("确认合并导入")
                }
            }

            Spacer(modifier = Modifier.height(4.dp))
        }
    }
}

/**
 * Non-intrusive progressive-disclosure help sheet opened strictly on demand from `?` buttons
 * or contextual inline links (`#201`). Contains zero external sideload URLs on Play Store.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun TtsHelpGuideSheet(
    topic: TtsHelpTopic,
    isPlayStoreChannel: Boolean,
    onDismiss: () -> Unit,
) {
    val (sheetTitle, sheetSubtitle) = when (topic) {
        TtsHelpTopic.OVERVIEW_COMPARE ->
            "怎么选最适合自己的语音方案？" to "从零配置到高拟真甜美女声，按网络与习惯任选其一，远程不可用时自动无缝回退本机"
        TtsHelpTopic.REMOTE_AZURE_F0 ->
            "Azure Speech F0 免费额度配置指引" to "微软官方免费层（F0），每月 50 万 Neural 字符，不会自动扣费"
        TtsHelpTopic.REMOTE_OPENAI ->
            "自建 / OpenAI 兼容语音服务说明" to "支持局域网电脑 / NAS 运行 Kokoro-FastAPI、GPT-SoVITS、CosyVoice 等开源项目"
        TtsHelpTopic.REMOTE_LEGADO ->
            "Legado 纯声明式 HTTP 模板说明" to "支持常见占位符直连，出于安全与商店合规刻意不执行 @js: 脚本"
        TtsHelpTopic.DUAL_VOICE_GENDER ->
            "旁白 / 对话分流与男女声识别说明" to "所有高阶分流能力均由用户自主开关，随时可一键切回单一朗读音色"
    }

    Wenku8ModalBottomSheet(
        onDismissRequest = onDismiss,
        modifier = Modifier.testTag(TtsSettingsTestTags.HELP_GUIDE_SHEET),
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .heightIn(max = 600.dp)
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 20.dp)
                .padding(bottom = 24.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                modifier = Modifier.fillMaxWidth(),
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = sheetTitle,
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.SemiBold,
                    )
                    Text(
                        text = sheetSubtitle,
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
                IconButton(
                    onClick = onDismiss,
                    modifier = Modifier.testTag(TtsSettingsTestTags.HELP_GUIDE_SHEET_CLOSE),
                ) {
                    Icon(Icons.Outlined.Close, contentDescription = "关闭说明")
                }
            }

            when (topic) {
                TtsHelpTopic.OVERVIEW_COMPARE -> {
                    TtsHelpGuideCard(
                        title = "1. 本机系统 / 开源离线引擎（最省心 · 零流量）",
                        body = if (isPlayStoreChannel) {
                            "直接使用手机已安装的 Google 语音或可在 Google Play 商店搜索获取的开源离线神经网络引擎（如 VoxSherpa，内置 Kokoro-82M 甜美中文女声）。安装后无需配置密钥，离线飞机模式也可流畅听书。"
                        } else {
                            "直接使用系统自带引擎，或安装开源离线神经网络引擎（如 VoxSherpa / SherpaTTS，内置 Kokoro-82M 甜美中文女声）。无需注册账号、完全离线运行、零流量消耗。"
                        },
                    )
                    TtsHelpGuideCard(
                        title = "2. Azure Speech F0 免费额度（最适合轻小说甜美女声）",
                        body = "微软 Azure 语音服务提供永久免费 F0 层（每月 50 万 Neural 字符，约等于免费听 5–6 卷轻小说），支持晓伊甜美少女、晓晓旁白、云希男声及欢快/温柔情感风格；本应用默认附带 45 万字符软上限与 64 MB 本地缓存保护。",
                    )
                    TtsHelpGuideCard(
                        title = "3. 自建 AI 语音 / Legado HTTP 模板（进阶玩家 · 无限额度）",
                        body = "若你在电脑或 NAS 上运行了 Kokoro-FastAPI、GPT-SoVITS、CosyVoice、IndexTTS 等开源接口，填写局域网地址即可无限次零费用听书；断网或服务离线时，本应用会自动热切回本机引擎续播当前句。",
                    )
                }

                TtsHelpTopic.REMOTE_AZURE_F0 -> {
                    TtsHelpGuideCard(
                        title = "步骤 1 · 创建免费 F0 语音资源",
                        body = "登录 Microsoft Azure 门户，搜索并创建「语音（Speech）」资源。区域推荐选择东亚（eastasia）或日本东部（japaneast），定价层务必选择「免费 F0（Free F0）」——该档位达 50 万字符/月后只会返回 429 限频，不会产生费用。",
                    )
                    TtsHelpGuideCard(
                        title = "步骤 2 · 复制密钥与区域代码",
                        body = "打开创建好的语音资源 →「密钥和终结点（Keys and Endpoint）」，复制「密钥 1」粘贴到本页密钥框并点击「加密保存密钥」，在区域栏填入对应的短代码（例如 eastasia）。",
                    )
                    TtsHelpGuideCard(
                        title = "步骤 3 · 省额度与超额熔断保护",
                        body = "本页默认开启 45 万字符月度软上限、64 MB 磁盘缓存（复听已缓存句零消耗）以及仅预取后 2 句策略；若遇 429 限频或 401/403 鉴权失败，客户端会在第 1 次失败时立即熔断并切换本机引擎，不浪费重试。",
                    )
                }

                TtsHelpTopic.REMOTE_OPENAI -> {
                    TtsHelpGuideCard(
                        title = "兼容接口格式",
                        body = "遵循标准 POST /v1/audio/speech（JSON 请求体含 model / input / voice / speed / response_format），可直接对接 Kokoro-FastAPI、GPT-SoVITS、CosyVoice、IndexTTS、Piper HTTP 及官方 OpenAI TTS。",
                    )
                    TtsHelpGuideCard(
                        title = "局域网地址常见避坑（重要）",
                        body = "127.0.0.1 或 localhost 仅指手机本机！若你的语音服务部署在同一 Wi-Fi 下的电脑、服务器或 NAS 上，请将 URL 改为电脑的局域网 IP（例如 http://192.168.1.20:8880/v1/audio/speech），并确保电脑防火墙放行对应端口。",
                    )
                    TtsHelpGuideCard(
                        title = "鉴权与网络省流",
                        body = "局域网无密码自建服务可将密钥留空；若配置了访问令牌，保存后会自动附带 Authorization: Bearer 请求头。建议同时开启「仅 Wi-Fi 使用远程语音」，出门在外自动切回本机离线朗读。",
                    )
                }

                TtsHelpTopic.REMOTE_LEGADO -> {
                    TtsHelpGuideCard(
                        title = "支持的安全占位符",
                        body = "模板 URL 与 POST Body 支持：{{speakText}}（原文）、{{speakTextUrlEncoded}}（URL 编码）、{{speakTextJsonEscaped}}（JSON 转义，适合 JSON 请求体）、{{speakSpeed}}（0–100 语速映射）与 {{voice}}（自定义音色参数）。",
                    )
                    TtsHelpGuideCard(
                        title = "为什么刻意拒绝 @js: / <js> 脚本？",
                        body = "为避免不可信规则夹带恶意脚本窃取信息，并满足应用商店禁止动态下发可执行代码的安全策略，本应用仅接受纯声明式 HTTP URL / Header / Body 模板；检测到 JavaScript 片段时会自动拦截并给出提示。",
                    )
                }

                TtsHelpTopic.DUAL_VOICE_GENDER -> {
                    TtsHelpGuideCard(
                        title = "「旁白 / 对话」分流如何工作？",
                        body = "开启后，系统会自动切分轻小说中的「…」/『…』/“…”对话片段，并与旁白分别使用不同音色（或轻微提升女声对话音调）。夹在旁白中的 4 字以内短词引号（如「圣剑」、「完全潜行」）会自动留在旁白中，避免语气突兀跳变。",
                    )
                    TtsHelpGuideCard(
                        title = "「自动识别对话男女角色（实验性）」的边界",
                        body = "该能力纯本地零联网运行，基于句首/句尾附近的主语线索（如她/少女/学姐 vs 他/少年/大叔）区分女声与男声对话。遇到多轮连续无主语对话时会自动保持默认女声，无法做到 100% 精准。该开关默认关闭，可按个人听感随时开启或关闭。",
                    )
                }
            }

            Text(
                text = "说明：第三方引擎与远程服务均由用户自主选择接入。您的 API 密钥仅使用 Android Keystore AES-GCM 加密保存在本机，不会写入备份或上传至任何第三方服务器。",
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
    }
}

@Composable
private fun TtsHelpGuideCard(
    title: String,
    body: String,
) {
    Surface(
        shape = MaterialTheme.shapes.medium,
        color = MaterialTheme.colorScheme.surfaceContainerLow,
        modifier = Modifier
            .fillMaxWidth()
            .einkHairlineBorder(MaterialTheme.shapes.medium),
    ) {
        Column(
            verticalArrangement = Arrangement.spacedBy(4.dp),
            modifier = Modifier.padding(12.dp),
        ) {
            Text(
                text = title,
                style = MaterialTheme.typography.labelLarge,
                color = MaterialTheme.colorScheme.primary,
                fontWeight = FontWeight.SemiBold,
            )
            Text(
                text = body,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurface,
            )
        }
    }
}
