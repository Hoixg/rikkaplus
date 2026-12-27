package me.rerere.rikkahub.data.datastore

import me.rerere.ai.provider.ChatGPTRegistration
import me.rerere.ai.provider.ProviderSetting
import me.rerere.ai.provider.apiKeyEntries
import me.rerere.tts.provider.TTSProviderSetting
import kotlin.uuid.Uuid

// Match the former presets exactly; reused IDs with user configuration remain editable.
private val REMOVED_RELAY_PRESETS = mapOf(
    Uuid.parse("1b1395ed-b702-4aeb-8bc1-b681c4456953") to ("AiHubMix" to "https://aihubmix.com/v1"),
    Uuid.parse("2a05506f-3a59-450a-a493-33a82bc85a81") to ("APIMart" to "https://api.apimart.ai/v1"),
    Uuid.parse("da93779f-3956-48cc-82ef-67bb482eaaf7") to ("302.AI" to "https://api.302.ai/v1"),
    Uuid.parse("aecf04fd-cb5c-4582-aed2-e8bf393923fd") to ("随想AI网关" to "https://sui-xiang.com/v1"),
    Uuid.parse("afbc54ad-807e-4455-9594-7d7a546356ad") to ("MaruCode" to "https://api.muteki.site/v1"),
)
private val REMOVED_RELAY_TTS_ID = Uuid.parse("e36b22ef-ca82-40ab-9e70-60cad861911c")

private fun ProviderSetting.isUnusedRemovedRelay(): Boolean {
    val preset = REMOVED_RELAY_PRESETS[id] ?: return false
    return this is ProviderSetting.OpenAI && name == preset.first && baseUrl.trimEnd('/') == preset.second &&
        apiKeyEntries().isEmpty() && models.isEmpty()
}

private fun TTSProviderSetting.isUnusedRemovedRelay(): Boolean =
    this is TTSProviderSetting.OpenAI && id == REMOVED_RELAY_TTS_ID && name == "AiHubMix" &&
        baseUrl.trimEnd('/') == "https://aihubmix.com/v1" && apiKey.isBlank() &&
        model == "gpt-4o-mini-tts" && voice == "alloy"

/** 读盘后和每次修改后都要过一遍，保证内存里的设置始终是规整的。 */
internal fun Settings.normalized(): Settings =
    withBuiltInDefaults().withoutInvalidReferences().withValuesInRange().withoutLegacyChatGPTCredentials()
        .withProviderChatGPTRegistrations()

// 提供商正在用的注册都记一份，提供商删掉以后还能沿用
private fun Settings.withProviderChatGPTRegistrations(): Settings =
    providers.filterIsInstance<ProviderSetting.ChatGPT>()
        .mapNotNull { it.registration }
        .fold(this) { settings, registration -> settings.withChatGPTRegistration(registration) }

/** 记下 [registration]，已有同一个 `client_id` 的就替换 */
internal fun Settings.withChatGPTRegistration(registration: ChatGPTRegistration): Settings = copy(
    chatGPTRegistrations = chatGPTRegistrations.filterNot { it.clientId == registration.clientId } + registration
)

/** [provider] 可以直接登录回去的 ChatGPT 账号，它上次用的排在最前，其余按最近使用排序 */
fun Settings.chatGPTAccountsFor(provider: ProviderSetting.ChatGPT): List<ChatGPTRegistration> =
    (listOfNotNull(provider.registration) + chatGPTRegistrations.asReversed()).distinctBy { it.clientId }

// 旧版本借用 Codex CLI 的 client_id 登录，拿到的凭据在官方接口上不能用，需要重新登录。旧备份里也可能有
internal fun Settings.withoutLegacyChatGPTCredentials(): Settings =
    mapChatGPTProviders { if (it.registration == null) it.copy(credential = null) else it }

/**
 * 去掉 ChatGPT 的登录凭据，用于设置离开本机的场合（备份、同步、推送给 Web 端）：
 * OpenAI 要求 token 只能保存在用户自己的设备上。没有密钥的注册信息保留，恢复后可以直接重新登录。
 */
internal fun Settings.withoutChatGPTCredentials(): Settings = mapChatGPTProviders { it.copy(credential = null) }

private fun Settings.mapChatGPTProviders(transform: (ProviderSetting.ChatGPT) -> ProviderSetting): Settings =
    copy(providers = providers.map { if (it is ProviderSetting.ChatGPT) transform(it) else it })

// 补齐缺失的内置提供商/助手/TTS，内置提供商的描述信息始终以代码里的为准
internal fun Settings.withBuiltInDefaults(): Settings {
    var providers = this.providers.filterNot { it.isUnusedRemovedRelay() }
        .ifEmpty { DEFAULT_PROVIDERS }.toMutableList()
    DEFAULT_PROVIDERS.forEach { defaultProvider ->
        if (providers.none { it.id == defaultProvider.id }) {
            providers.add(defaultProvider.copyProvider())
        }
    }
    providers = providers.map { provider ->
        val defaultProvider = DEFAULT_PROVIDERS.find { it.id == provider.id }
        if (defaultProvider != null) {
            provider.copyProvider(
                builtIn = defaultProvider.builtIn,
                description = defaultProvider.description,
                shortDescription = defaultProvider.shortDescription,
            )
        } else if (provider.id in REMOVED_RELAY_PRESETS) {
            provider.copyProvider(builtIn = false, description = {}, shortDescription = {})
        } else {
            provider
        }
    }.toMutableList()
    // 内置助手可以删除，只在一个都不剩时补回，不按 id 逐个补齐
    val assistants = this.assistants.ifEmpty { DEFAULT_ASSISTANTS }
    val ttsProviders = this.ttsProviders.filterNot { it.isUnusedRemovedRelay() }
        .ifEmpty { DEFAULT_TTS_PROVIDERS }.toMutableList()
    DEFAULT_TTS_PROVIDERS.forEach { defaultTTSProvider ->
        if (ttsProviders.none { provider -> provider.id == defaultTTSProvider.id }) {
            ttsProviders.add(defaultTTSProvider.copyProvider())
        }
    }
    return copy(
        providers = providers,
        assistants = assistants,
        ttsProviders = ttsProviders,
        selectedTTSProviderId = if (selectedTTSProviderId == REMOVED_RELAY_TTS_ID &&
            ttsProviders.none { it.id == selectedTTSProviderId }
        ) {
            DEFAULT_SYSTEM_TTS_ID
        } else {
            selectedTTSProviderId
        },
    )
}

// 去重并清理无效引用
internal fun Settings.withoutInvalidReferences(): Settings {
    val settings = this
    val validMcpServerIds = settings.mcpServers.map { it.id }.toSet()
    val validModeInjectionIds = settings.modeInjections.map { it.id }.toSet()
    val validLorebookIds = settings.lorebooks.map { it.id }.toSet()
    val validQuickMessageIds = settings.quickMessages.map { it.id }.toSet()
    val validModelIds by lazy { settings.providers.flatMap { it.models }.mapTo(HashSet()) { it.id } }
    val asrProviders = settings.asrProviders.distinctBy { it.id }
    return settings.copy(
        // 选中的助手被删除后改选第一个，避免直接读 assistantId 的地方拿到失效的 ID
        assistantId = settings.assistantId
            .takeIf { id -> settings.assistants.any { it.id == id } }
            ?: settings.assistants.firstOrNull()?.id
            ?: settings.assistantId,
        providers = settings.providers.distinctBy { it.id }.map { provider ->
            provider.copyProvider(models = provider.models.distinctBy { model -> model.id })
        },
        assistants = settings.assistants.distinctBy { it.id }.map { assistant ->
            assistant.copy(
                // 过滤掉不存在的 MCP 服务器 ID
                mcpServers = assistant.mcpServers.filter { serverId ->
                    serverId in validMcpServerIds
                }.toSet(),
                // 过滤掉不存在的模式注入 ID
                modeInjectionIds = assistant.modeInjectionIds.filter { id ->
                    id in validModeInjectionIds
                }.toSet(),
                // 过滤掉不存在的 Lorebook ID
                lorebookIds = assistant.lorebookIds.filter { id ->
                    id in validLorebookIds
                }.toSet(),
                // 过滤掉不存在的快捷消息 ID
                quickMessageIds = assistant.quickMessageIds.filter { id ->
                    id in validQuickMessageIds
                }.toSet()
            )
        },
        ttsProviders = settings.ttsProviders.distinctBy { it.id },
        asrProviders = asrProviders,
        selectedASRProviderId = settings.selectedASRProviderId
            ?.takeIf { id -> asrProviders.any { provider -> provider.id == id } }
            ?: asrProviders.firstOrNull()?.id,
        favoriteModels = settings.favoriteModels.filter { it in validModelIds }.distinct(),
        modeInjections = settings.modeInjections.distinctBy { it.id },
        lorebooks = settings.lorebooks.distinctBy { it.id },
        quickMessages = settings.quickMessages.distinctBy { it.id },
    )
}

// 把取值收回合法范围，比如删掉搜索服务后选中的下标可能越界
private fun Settings.withValuesInRange(): Settings = copy(
    termuxConfig = termuxConfig.normalized(),
    searchServiceSelected = searchServiceSelected.coerceIn(0, (searchServices.size - 1).coerceAtLeast(0)),
    defaultTTSPlaybackSpeed = defaultTTSPlaybackSpeed.coerceIn(0.5f, 2.0f),
    autoCompressThreshold = autoCompressThreshold.coerceIn(AUTO_COMPRESS_THRESHOLD_RANGE),
)

/** 自动压缩触发比例的可选范围，设置页的滑块也用它 */
val AUTO_COMPRESS_THRESHOLD_RANGE = 0.5f..0.95f
