package io.legado.app.help

import io.legado.app.data.appDb
import io.legado.app.data.entities.BookSource
import io.legado.app.data.entities.DictRule
import io.legado.app.data.entities.HttpTTS
import io.legado.app.data.entities.KeyboardAssist
import io.legado.app.data.entities.ReplaceRule
import io.legado.app.data.entities.RssSource
import io.legado.app.data.entities.TxtTocRule
import io.legado.app.data.repository.HttpTtsRepository
import io.legado.app.domain.gateway.ReadStyleGateway
import io.legado.app.domain.model.readaloud.ReadAloudVoice
import io.legado.app.domain.model.readaloud.VoiceCatalogEntry
import io.legado.app.domain.usecase.SyncReadAloudVoicesUseCase
import io.legado.app.help.book.ContentProcessor
import io.legado.app.help.config.LocalConfig
import io.legado.app.help.config.ThemeConfigStore
import io.legado.app.help.config.ReadBookConfig
import io.legado.app.help.config.parseReadStyleConfigList
import io.legado.app.help.coroutine.Coroutine
import io.legado.app.model.BookCover
import io.legado.app.model.ReadSessionState
import io.legado.app.utils.GSON
import io.legado.app.utils.fromJsonArray
import io.legado.app.utils.fromJsonObject
import io.legado.app.utils.printOnDebug
import org.koin.core.context.GlobalContext
import splitties.init.appCtx

object DefaultData {

    fun upVersion() {
        // 只读判断，无副作用：是否有待迁移项不依赖 MainActivity 写入
        // LocalConfig.versionCode 的时机，因此不受 Activity 启动顺序影响。
        if (!hasPendingMigration) {
            return
        }
        Coroutine.async {
            // 每项独立执行：单项失败不影响其余项；
            // 只有导入成功才提交标记，失败的项下次冷启动会重试。
            migrate(LocalConfig.needUpHttpTTS, ::importDefaultHttpTTS, LocalConfig::markHttpTTSUpToDate)
            migrate(
                LocalConfig.needUpTxtTocRule,
                ::importDefaultTocRules,
                LocalConfig::markTxtTocRuleUpToDate
            )
            migrate(
                LocalConfig.needUpRssSources,
                ::importDefaultRssSources,
                LocalConfig::markRssSourcesUpToDate
            )
            migrate(LocalConfig.needUpDictRule, ::importDefaultDictRules, LocalConfig::markDictRuleUpToDate)
            migrate(
                LocalConfig.needUpBookSources,
                ::importDefaultBookSources,
                LocalConfig::markBookSourcesUpToDate
            )
            migrate(
                LocalConfig.needUpReplaceRules,
                ::importDefaultReplaceRules,
                LocalConfig::markReplaceRulesUpToDate
            )
            migrate(
                LocalConfig.needUpReadConfigs,
                ::importDefaultReadConfigs,
                LocalConfig::markReadConfigsUpToDate
            )
        }.onError {
            it.printOnDebug()
        }
    }

    private val hasPendingMigration: Boolean
        get() = LocalConfig.needUpHttpTTS || LocalConfig.needUpTxtTocRule ||
                LocalConfig.needUpRssSources || LocalConfig.needUpDictRule ||
                LocalConfig.needUpBookSources || LocalConfig.needUpReplaceRules ||
                LocalConfig.needUpReadConfigs

    private fun migrate(needed: Boolean, import: () -> Unit, mark: () -> Unit) {
        if (!needed) return
        runCatching(import)
            .onSuccess { mark() }
            .onFailure { it.printOnDebug() }
    }

    private val retiredHttpTTS by lazy {
        appCtx.assets.open("defaultData/retiredHttpTTS.json").bufferedReader().use {
            HttpTTS.fromJsonArray(it.readText()).getOrThrow()
        }
    }

    // 负 ID 也可能是用户导入的。只移除未编辑的历史预置，忽略每次安装时生成的时间戳。
    internal fun isRetiredHttpTts(source: HttpTTS): Boolean =
        source.id < 0 && retiredHttpTTS.any { preset ->
            // 旧备份的 Gson 省略 null，重新读入时会用 HttpTTS 的构造默认值。
            preset.id == source.id && preset.copy(
                lastUpdateTime = source.lastUpdateTime,
                concurrentRate = preset.concurrentRate ?: "0",
                enabledCookieJar = preset.enabledCookieJar ?: false,
            ) == source.copy(
                concurrentRate = source.concurrentRate ?: "0",
                enabledCookieJar = source.enabledCookieJar ?: false,
            )
        }

    val readConfigs: List<ReadBookConfig.Config> by lazy {
        val json = String(
            appCtx.assets.open("defaultData/${ReadBookConfig.configFileName}")
                .readBytes()
        )
        parseReadStyleConfigList(GSON, json).getOrNull()
            ?: emptyList()
    }

    val txtTocRules: List<TxtTocRule> by lazy {
        val json = String(
            appCtx.assets.open("defaultData/txtTocRule.json")
                .readBytes()
        )
        GSON.fromJsonArray<TxtTocRule>(json).getOrNull() ?: emptyList()
    }

    val themeConfigs: List<ThemeConfigStore.Config> by lazy {
        val json = String(
            appCtx.assets.open("defaultData/${ThemeConfigStore.configFileName}")
                .readBytes()
        )
        GSON.fromJsonArray<ThemeConfigStore.Config>(json).getOrNull() ?: emptyList()
    }

    val rssSources: List<RssSource> by lazy {
        val json = String(
            appCtx.assets.open("defaultData/rssSources.json")
                .readBytes()
        )
        GSON.fromJsonArray<RssSource>(json).getOrDefault(emptyList())
    }

    val bookSources: List<BookSource> by lazy {
        val json = String(
            appCtx.assets.open("defaultData/bookSources.json")
                .readBytes()
        )
        GSON.fromJsonArray<BookSource>(json).getOrDefault(emptyList())
    }

    val replaceRules: List<ReplaceRule> by lazy {
        val json = String(
            appCtx.assets.open("defaultData/replaceRules.json")
                .readBytes()
        )
        GSON.fromJsonArray<ReplaceRule>(json).getOrDefault(emptyList())
    }

    val coverRule: BookCover.CoverRule by lazy {
        val json = String(
            appCtx.assets.open("defaultData/coverRule.json")
                .readBytes()
        )
        GSON.fromJsonObject<BookCover.CoverRule>(json).getOrThrow()
    }

    val dictRules: List<DictRule> by lazy {
        val json = String(
            appCtx.assets.open("defaultData/dictRules.json")
                .readBytes()
        )
        GSON.fromJsonArray<DictRule>(json).getOrThrow()
    }

    val keyboardAssists: List<KeyboardAssist> by lazy {
        val json = String(
            appCtx.assets.open("defaultData/keyboardAssists.json")
                .readBytes()
        )
        GSON.fromJsonArray<KeyboardAssist>(json).getOrThrow()
    }

    fun importDefaultHttpTTS() {
        val repository = GlobalContext.get().get<HttpTtsRepository>()
        kotlinx.coroutines.runBlocking {
            val retired = repository.getAll().filter(::isRetiredHttpTts)
            if (retired.isNotEmpty()) repository.delete(*retired.toTypedArray())
            val syncVoices = GlobalContext.get().get<SyncReadAloudVoicesUseCase>()
            val allHttp = repository.getAll()
            val entries = buildList {
                add(
                    VoiceCatalogEntry(
                        engineType = ReadAloudVoice.ENGINE_SYSTEM,
                        engineId = "",
                        displayName = appCtx.getString(io.legado.app.R.string.system_tts),
                    )
                )
                allHttp.forEach { tts ->
                    add(
                        VoiceCatalogEntry(
                            engineType = ReadAloudVoice.ENGINE_HTTP,
                            engineId = tts.id.toString(),
                            displayName = tts.name,
                            sourceRevision = tts.lastUpdateTime,
                        )
                    )
                }
            }
            syncVoices(
                entries = entries,
                managedSources = setOf(ReadAloudVoice.MANAGED_BY_CONFIGURED_TTS),
                removeMissingEngineTypes = setOf(ReadAloudVoice.ENGINE_HTTP),
            )
        }
    }

    fun importDefaultTocRules() {
        appDb.txtTocRuleDao.deleteDefault()
        appDb.txtTocRuleDao.insert(*txtTocRules.toTypedArray())
    }

    fun importDefaultRssSources() {
        appDb.rssSourceDao.deleteDefault()
        appDb.rssSourceDao.insert(*rssSources.toTypedArray())
    }

    /**
     * 历史上内置过、但源站已不可解析的词典规则（规则名 -> 旧 urlRule）。
     * 只在 urlRule 与旧内置值完全一致时删除，避免误删用户自建的同名规则。
     */
    private val obsoleteDictRules = mapOf(
        "百度汉语" to "https://dict.baidu.com/s?wd={{key}}"
    )

    fun importDefaultDictRules() {
        // 清理已失效的内置词典规则（源站改为前端渲染，规则无法解析出内容）
        obsoleteDictRules.forEach { (name, urlRule) ->
            val existing = appDb.dictRuleDao.getByName(name) ?: return@forEach
            if (existing.urlRule == urlRule) appDb.dictRuleDao.deleteByName(name)
        }
        appDb.dictRuleDao.insert(*dictRules.toTypedArray())
    }

    private const val XIMALAYA = "https://www.ximalaya.com"

    // 备份可能在升级标记已提交之后才恢复旧内置源。只替换已知的未修改规则，保留分组和开关。
    internal fun upgradeBundledAudioSource(old: BookSource): BookSource {
        if (old.bookSourceUrl != XIMALAYA) return old
        val content = old.ruleContent ?: return old
        // 3.4 仅需升级原版播放脚本。保留用户的文稿、登录、目录和其他设置。
        if (ruleDigest(content.content.orEmpty()) ==
            "95f971b6f33d64b85ea0f9d5dfa2ea1a7ef02d3ade62f3d392848ca7a8c348f3"
        ) {
            val fresh = bookSources.single { it.bookSourceUrl == XIMALAYA }
            val script = fresh.ruleContent?.content ?: return old
            return old.copy(ruleContent = content.copy(content = script))
        }
        if (content.subContent != null) return old
        val toc = old.ruleToc ?: return old
        if (content.copy(content = null) != io.legado.app.data.entities.rule.ContentRule() ||
            toc.copy(chapterList = null, chapterName = null, chapterUrl = null, nextTocUrl = null,
                isVip = null) != io.legado.app.data.entities.rule.TocRule()
        ) return old
        val rules = listOf(old.header, old.loginUrl, toc.chapterList, toc.chapterName, toc.chapterUrl,
            toc.nextTocUrl, toc.isVip, content.content).joinToString("\n") { it.orEmpty() }
        val digest = ruleDigest(rules)
        // 两代旧内置规则，分组调整导致 lastUpdateTime 改变时也可识别。
        if (digest != "567cc650d55c426df7a6b9502b0c01cc2ae1b0759d99e36c08843e34b8a9241e" &&
            digest != "2b26c570349a754186f2dee37b75eb1677ecd2016fb52736ced79daba11ba3ed"
        ) return old
        val fresh = bookSources.single { it.bookSourceUrl == XIMALAYA }
        return old.copy(
            header = fresh.header,
            loginUrl = fresh.loginUrl,
            ruleToc = fresh.ruleToc?.copy(),
            ruleContent = fresh.ruleContent?.copy(),
            bookSourceComment = fresh.bookSourceComment,
            lastUpdateTime = fresh.lastUpdateTime,
        )
    }

    private fun ruleDigest(text: String) = java.security.MessageDigest.getInstance("SHA-256")
        .digest(text.replace("\r\n", "\n").toByteArray())
        .joinToString("") { "%02x".format(it) }

    fun importDefaultBookSources() {
        val dao = appDb.bookSourceDao
        if (LocalConfig.getInt("bookSourceVersion", 0) >= 4) {
            val old = dao.getBookSource(XIMALAYA) ?: return
            val upgraded = upgradeBundledAudioSource(old)
            if (upgraded !== old) dao.update(upgraded)
            return
        }
        val validSources = bookSources.filter { it.bookSourceUrl.isNotBlank() }
        if (validSources.isNotEmpty()) dao.insert(*validSources.toTypedArray())
    }

    fun importDefaultReplaceRules() {
        appDb.replaceRuleDao.deleteDefault()
        if (replaceRules.isNotEmpty()) {
            appDb.replaceRuleDao.insert(*replaceRules.toTypedArray())
            ContentProcessor.upReplaceRules()
        }
    }

    fun importDefaultReadConfigs() {
        GlobalContext.get().get<ReadStyleGateway>().migrateBundledTypography()
        ReadSessionState.invalidateBackgroundCache()
    }
}
