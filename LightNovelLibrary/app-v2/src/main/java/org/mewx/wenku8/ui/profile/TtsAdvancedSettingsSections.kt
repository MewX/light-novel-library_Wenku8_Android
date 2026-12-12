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
import androidx.compose.material.icons.outlined.AutoAwesome
import androidx.compose.material.icons.outlined.CheckCircle
import androidx.compose.material.icons.outlined.CleaningServices
import androidx.compose.material.icons.outlined.Close
import androidx.compose.material.icons.outlined.Cloud
import androidx.compose.material.icons.outlined.ContentCopy
import androidx.compose.material.icons.outlined.Delete
import androidx.compose.material.icons.outlined.Key
import androidx.compose.material.icons.outlined.NetworkCheck
import androidx.compose.material.icons.outlined.RecordVoiceOver
import androidx.compose.material.icons.outlined.Translate
import androidx.compose.material.icons.outlined.Tune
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
import org.mewx.wenku8.tts.TtsBackendType
import org.mewx.wenku8.tts.TtsPronunciationRule
import org.mewx.wenku8.tts.TtsPronunciationRuleCodec
import org.mewx.wenku8.tts.TtsRemoteAudioSynthesizer
import org.mewx.wenku8.tts.TtsRemotePresets
import org.mewx.wenku8.tts.TtsRemoteProfile
import org.mewx.wenku8.tts.TtsRemoteProfileCodec
import org.mewx.wenku8.tts.TtsRemoteProviderType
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

/**
 * Backend selector card allowing users to choose between local Android system/offline TTS
 * engines and free/self-hosted remote HTTP AI speech synthesis (`#201`).
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun TtsBackendSelectorSection(
    activeBackend: TtsBackendType,
    onSelectBackend: (TtsBackendType) -> Unit,
) {
    val isRemote = activeBackend == TtsBackendType.FREE_REMOTE_OR_SELF_HOSTED
    ProfileSegmentedListSection(title = "语音合成方式") {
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
    onProfileChanged: (TtsRemoteProfile) -> Unit,
    onApplyCuteFemalePreset: (TtsRemoteProfile) -> Unit,
    onSecretMutated: () -> Unit,
    onFeedback: (String) -> Unit,
) {
    item(key = "tts_remote_provider_presets") {
        TtsRemoteProviderTypeAndPresetsCard(
            preferences = preferences,
            onProfileChanged = onProfileChanged,
            onApplyCuteFemalePreset = onApplyCuteFemalePreset,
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
    onFeedback: (String) -> Unit,
) {
    val profile = remember(preferences.ttsRemoteProfileJson) {
        TtsRemoteProfileCodec.decode(preferences.ttsRemoteProfileJson)
    }
    ProfileSegmentedListSection(title = "远程 / 自建 AI 语音服务") {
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
                    Text(
                        text = if (hasSavedSecret) "密钥状态：已加密保存" else "密钥状态：未配置",
                        style = MaterialTheme.typography.labelMedium,
                        color = if (hasSavedSecret) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.testTag(TtsSettingsTestTags.REMOTE_API_KEY_STATUS),
                    )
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
                                secretStore.putSecret(secretKeyId, pendingSecretInput.trim())
                                pendingSecretInput = ""
                                onSecretMutated()
                                onFeedback("密钥已安全加密保存至本机 Keystore")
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

/**
 * Light-novel dual-voice (narration vs. dialogue) & speaker gender recognition controls (`#201`).
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun TtsDualVoiceAndGenderSection(
    preferences: Wenku8UserPreferences,
    availableVoices: List<TtsVoiceDescriptor>,
    ttsPreferencesActions: TtsPreferencesActions,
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

    ProfileSegmentedListSection(title = "轻小说「旁白 / 对话」与男女声识别") {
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
                title = "自动识别对话男女角色",
                subtitle = "结合上下文主语（她/少女/学姐 vs 他/少年/大叔）自动区分女声与男声对话",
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
