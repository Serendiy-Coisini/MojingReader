package io.legado.app.help

import io.legado.app.data.appDb
import io.legado.app.data.entities.BookSource
import io.legado.app.data.entities.DictRule
import io.legado.app.data.entities.HttpTTS
import io.legado.app.data.entities.KeyboardAssist
import io.legado.app.data.entities.ReplaceRule
import io.legado.app.data.entities.RssSource
import io.legado.app.data.entities.TxtTocRule
import io.legado.app.domain.gateway.ReadStyleGateway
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

    val httpTTS: List<HttpTTS> by lazy {
        val json =
            String(
                appCtx.assets.open("defaultData/httpTTS.json")
                    .readBytes()
            )
        HttpTTS.fromJsonArray(json).getOrElse {
            emptyList()
        }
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
        appDb.httpTTSDao.deleteDefault()
        appDb.httpTTSDao.insert(*httpTTS.toTypedArray())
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

    private val lowQualityBookSourceRegex = Regex(
        "(?i)(飞卢|faloo|话本|ihuaben|同人|trxs|耽美|海棠|po18|18禁|lofter|sf轻小说|sfacg|菠萝包|刺猬猫|ciweimao|次元姬|轻之文库|linovel|动漫之家|dmzj)"
    )

    fun importDefaultBookSources() {
        val validSources = bookSources.filter { it.bookSourceUrl.isNotBlank() }
        val validUrls = validSources.mapTo(hashSetOf()) { it.bookSourceUrl }
        val previousVersion = LocalConfig.getInt("bookSourceVersion", 0)
        val allExisting = appDb.bookSourceDao.all
        val obsolete = allExisting.filter { source ->
            val tag = "${source.bookSourceName} ${source.bookSourceGroup.orEmpty()} ${source.bookSourceUrl}"
            (previousVersion in 1..4 && source.bookSourceUrl !in validUrls) ||
                lowQualityBookSourceRegex.containsMatchIn(tag)
        }
        if (obsolete.isNotEmpty()) {
            appDb.bookSourceDao.delete(*obsolete.toTypedArray())
        }
        if (validSources.isNotEmpty()) {
            appDb.bookSourceDao.insert(*validSources.toTypedArray())
        }
    }

    fun importDefaultReplaceRules() {
        appDb.replaceRuleDao.deleteDefault()
        if (replaceRules.isNotEmpty()) {
            appDb.replaceRuleDao.insert(*replaceRules.toTypedArray())
            ContentProcessor.upReplaceRules()
        }
    }

    fun importDefaultReadConfigs() {
        ensureBundledFontsInstalled(appCtx)
        val gateway = runCatching { GlobalContext.get().get<ReadStyleGateway>() }.getOrNull()
        if (gateway != null && gateway.currentState.selectedIndex == 0) {
            val cur = ReadBookConfig.durConfig
            if (cur.bgType != 1 || cur.bgStr != "烟雨青墨.jpg" || cur.textFont.isBlank()) {
                gateway.applyPreset(0)
            }
        }
        ReadSessionState.invalidateBackgroundCache()
    }

}