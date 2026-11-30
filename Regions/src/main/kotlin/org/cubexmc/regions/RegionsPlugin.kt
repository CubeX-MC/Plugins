package org.cubexmc.regions

import io.papermc.paper.plugin.lifecycle.event.types.LifecycleEvents
import org.cubexmc.config.ConfigReload
import org.cubexmc.config.MigrationException
import org.cubexmc.config.MigrationRunner
import org.cubexmc.config.ReloadChain
import org.cubexmc.config.ReloadFailurePolicy
import org.cubexmc.config.ReloadReport
import org.cubexmc.config.ResourceFiles
import org.cubexmc.core.CubexPlugin
import org.cubexmc.core.Reloadable
import org.cubexmc.integrations.OptionalServiceConnector
import org.cubexmc.regions.command.RegionsCommand
import org.cubexmc.regions.capability.BuiltInRegionCapabilities
import org.cubexmc.regions.capability.CapabilityCatalog
import org.cubexmc.regions.capability.CapabilityKind
import org.cubexmc.regions.capability.ModeParameterSchema
import org.cubexmc.regions.match.MatchStore
import org.cubexmc.regions.config.LanguageManager
import org.cubexmc.regions.config.RegionBaseline
import org.cubexmc.regions.effect.ScopedEffectService
import org.cubexmc.regions.flag.RegionFlagRegistry
import org.cubexmc.regions.gui.RegionsGui
import org.cubexmc.regions.integration.BuiltInRegionSources
import org.cubexmc.regions.integration.FallbackUnionProvider
import org.cubexmc.regions.integration.LandsUnionProvider
import org.cubexmc.regions.integration.contract.ContractRewardFundingProvider
import org.cubexmc.regions.integration.RegionSourceRegistry
import org.cubexmc.regions.integration.UnionProviderRegistry
import org.cubexmc.regions.listener.PlayerLifecycleListener
import org.cubexmc.regions.mode.CombatModeService
import org.cubexmc.regions.mode.RaceModeService
import org.cubexmc.regions.mode.RegionModeRegistry
import org.cubexmc.regions.mode.RoundModeService
import org.cubexmc.regions.model.RegionTrigger
import org.cubexmc.regions.model.ValidationSeverity
import org.cubexmc.regions.service.RegionActionRegistry
import org.cubexmc.regions.service.RegionAuditService
import org.cubexmc.regions.service.RegionAuthorityService
import org.cubexmc.regions.service.RegionConditionRegistry
import org.cubexmc.regions.service.RegionDetectionService
import org.cubexmc.regions.service.RegionFlagService
import org.cubexmc.regions.service.RegionLifecycleService
import org.cubexmc.regions.service.RegionOverlapResolver
import org.cubexmc.regions.service.RegionPublishingService
import org.cubexmc.regions.service.RegionRegistry
import org.cubexmc.regions.service.RegionSessionService
import org.cubexmc.regions.service.RegionTemplateService
import org.cubexmc.regions.service.RegionTriggerService
import org.cubexmc.regions.service.RegionTrialService
import org.cubexmc.regions.service.RegionValidationService
import org.cubexmc.regions.storage.RegionStorage
import org.cubexmc.regions.storage.RewardFundingStore
import org.cubexmc.regions.reward.RewardFundingService
import org.cubexmc.regions.reward.RewardFundingRuntime
import org.cubexmc.scheduler.CubexScheduler
import org.cubexmc.scheduler.CubexTask
import java.io.File
import kotlin.math.max

class RegionsPlugin : CubexPlugin() {
    private val matchAdmission = org.cubexmc.regions.match.MatchAdmission()

    fun reserveMatchEntry(playerId: java.util.UUID, matchId: java.util.UUID): String? {
        if (combatModeService?.isGearEscrowed(playerId) == true ||
            raceModeService?.isGearEscrowed(playerId) == true ||
            roundModeService?.isGearEscrowed(playerId) == true
        ) return "game.match.join.restoring"
        return matchAdmission.reserve(playerId, matchId)
    }

    fun releaseMatchEntry(playerId: java.util.UUID, matchId: java.util.UUID) = matchAdmission.release(playerId, matchId)

    fun releaseMatchEntries(matchId: java.util.UUID) = matchAdmission.releaseMatch(matchId)
    private var resourceFiles: ResourceFiles? = null
    private var languageManager: LanguageManager? = null
    private var regionStorage: RegionStorage? = null
    private var regionRegistry: RegionRegistry? = null
    private var sourceRegistry: RegionSourceRegistry? = null
    private var unionProviderRegistry: UnionProviderRegistry? = null
    private var modeRegistry: RegionModeRegistry? = null
    private var matchStore: MatchStore? = null
    private var combatModeService: CombatModeService? = null
    private var raceModeService: RaceModeService? = null
    private var roundModeService: RoundModeService? = null
    private var flagRegistry: RegionFlagRegistry? = null
    private var effectService: ScopedEffectService? = null
    private var actionRegistry: RegionActionRegistry? = null
    private var conditionRegistry: RegionConditionRegistry? = null
    private var authorityService: RegionAuthorityService? = null
    private var auditService: RegionAuditService? = null
    private var lifecycleService: RegionLifecycleService? = null
    private var publishingService: RegionPublishingService? = null
    private var overlapResolver: RegionOverlapResolver? = null
    private var capabilityCatalog: CapabilityCatalog? = null
    private var sessionService: RegionSessionService? = null
    private var detectionService: RegionDetectionService? = null
    private var triggerService: RegionTriggerService? = null
    private var flagService: RegionFlagService? = null
    private var guiService: RegionsGui? = null
    private var validationService: RegionValidationService? = null
    private var templateService: RegionTemplateService? = null
    private var trialService: RegionTrialService? = null
    private var cubexScheduler: CubexScheduler? = null
    private var rewardFundingStore: RewardFundingStore? = null
    private var rewardFundingService: RewardFundingRuntime? = null
    private var watchdogTask: CubexTask? = null
    private var effectRefreshTask: CubexTask? = null
    private var timerTriggerTask: CubexTask? = null

    override fun enablePlugin() {
        cubexScheduler = CubexScheduler.bindTo(this)
        resourceFiles = ResourceFiles(this)
        saveDefaultFiles()
        verifyBaselineFiles()
        reloadConfig()

        languageManager = LanguageManager(this)
        lang().load()

        sourceRegistry = RegionSourceRegistry()
        BuiltInRegionSources.registerAll(sources(), this)
        if (
            config.getBoolean("integrations.lands.required-for-startup", false) &&
            sources().find("lands")?.isAvailable() != true
        ) {
            throw IllegalStateException("Lands is required by config but is not available.")
        }
        configureAuthority()
        unionProviderRegistry = UnionProviderRegistry()
        unions().register(LandsUnionProvider(this))
        unions().register(FallbackUnionProvider())
        unions().setPreferred(config.getString("integrations.union-provider", "lands") ?: "lands")

        rewardFundingStore = bind(RewardFundingStore(File(dataFolder, "reward-funding.yml"), log()))
        fundingStore().reload()
        rewardFundingService = RewardFundingService(
            ContractRewardFundingProvider(OptionalServiceConnector(server), log()),
            fundingStore(),
            { playerId -> unions().active()?.getUnion(playerId)?.id },
            log(),
        )
        val fundingRecovery = rewards().reconcile()
        fundingRecovery.filterNot { it.successful }.forEach {
            log().warn("Reward funding recovery remains pending (${it.code}): ${it.detail}")
        }

        modeRegistry = RegionModeRegistry()
        // 玩法清单只有一处真相：注册、能力目录与参数表都读 ModeParameterSchema，
        // 新增玩法时不会出现"注册了但没 descriptor"或"有 descriptor 但没注册"。
        ModeParameterSchema.ALL_MODES.forEach { modes().register(it) }

        flagRegistry = RegionFlagRegistry()
        flags().registerDefaults()

        effectService = ScopedEffectService(this)
        effects().registerDefaults()

        actionRegistry = RegionActionRegistry()
        actions().registerDefaults()

        conditionRegistry = RegionConditionRegistry()
        conditions().registerDefaults()

        capabilityCatalog = CapabilityCatalog()
        BuiltInRegionCapabilities.registerAll(capabilities())
        verifyCapabilityCatalog()

        triggerService = RegionTriggerService(this)
        // 「每块场地最后一次比赛结果」对八种玩法是同一件事,所以只有一个 store:
        // 战斗层、竞速与捉迷藏都写进这里,`/regions game <id> result` 与大厅结果卡读同一份。
        matchStore = bind(MatchStore(File(dataFolder, "matches.yml"), log()))
        matchStore().reload()
        combatModeService = CombatModeService(this)
        raceModeService = RaceModeService(this)
        roundModeService = RoundModeService(this)
        sessionService = RegionSessionService(this, effects())
        detectionService = RegionDetectionService(this)
        flagService = RegionFlagService(this)
        templateService = RegionTemplateService(
            File(dataFolder, "templates.yml"),
            builtIns = { javaClass.getResourceAsStream("/templates.yml") },
        )
        logMergedBuiltInTemplates(templates().load())
        guiService = RegionsGui(this)
        // Every store is a Terminable, so bind() owns shutdown flushing; TerminableRegistry closes
        // them in reverse registration order.
        regionStorage = bind(RegionStorage(this))
        storage().load()
        overlapResolver = RegionOverlapResolver()
        validationService = RegionValidationService(
            sources(),
            modes(),
            flags(),
            effects(),
            actions(),
            conditions(),
            capabilities(),
            overlaps(),
            rewards(),
        )
        regionRegistry = RegionRegistry(storage(), validation())
        auditService = bind(RegionAuditService(this))
        audit().load()
        lifecycleService = RegionLifecycleService(this)
        publishingService = RegionPublishingService(this)
        trialService = RegionTrialService(this)
        lifecycle().reconcile()

        registerListener(PlayerLifecycleListener(this))
        registerListener(org.cubexmc.regions.listener.GearTransferListener(this))
        registerListener(gui())
        registerCommand()
        scheduleWatchdog()
        scheduleEffectRefresh()
        scheduleTimerTriggers()
        restoreOnlinePlayersAfterEnable()

        log().info("Regions enabled with ${regions().all().size} configured regions.")
    }

    override fun disablePlugin() {
        runShutdownCleanup()
    }

    /**
     * enablePlugin 可能在任意一步抛错——onEnable 失败后 Bukkit 仍会调用 onDisable，
     * 此时上面的访问器（combatModes() 等）会因服务未构造而抛 IllegalStateException，
     * 把一次启动失败放大成关闭阶段的二次报错。这里直接走可空字段，按实际初始化状态清理；
     * 每步独立兜底，一步失败不影响其余清理。
     *
     * internal 是给 [RegionsPluginLifecycleTest] 的测试缝：disablePlugin 本身保持 protected。
     */
    internal fun runShutdownCleanup() {
        shutdownStep("combat-modes") { combatModeService?.cleanupAll("plugin-disable", shuttingDown = true) }
        shutdownStep("combat-timers") { combatModeService?.stopTicking() }
        shutdownStep("round-modes") { roundModeService?.cleanupAll("plugin-disable", shuttingDown = true) }
        shutdownStep("race-modes") { raceModeService?.cleanupAll("plugin-disable", shuttingDown = true) }
        shutdownStep("trials") { trialService?.cleanupAll("plugin-disable", shuttingDown = true) }
        shutdownStep("sessions") { sessionService?.cleanupAll("plugin-disable", shuttingDown = true) }
        shutdownStep("storage-flush") { regionStorage?.flushIfDirty() }
    }

    private fun shutdownStep(name: String, action: Runnable) {
        try {
            action.run()
        } catch (failure: Exception) {
            log().severe("Regions shutdown step '$name' failed: ${failure.message}")
        }
    }

    /**
     * Reloads config, language and on-disk data as a named [ReloadChain].
     *
     * Two ordering rules make this more than a list of calls, and both are expressed by the chain
     * rather than by hand-rolled flags:
     *
     * - the data stages are **gated** on the flush succeeding. `regions.yml` is only written on
     *   shutdown or when a flush is asked for, so a draft edited through the GUI lives in memory
     *   until then; reloading it from disk after a failed flush silently discards that edit;
     * - the baseline check uses [ReloadFailurePolicy.ABORT], because reloading config or language on
     *   top of a data set this build cannot read is worse than leaving the running state alone.
     *
     * Returns the report so the command layer can tell the operator which stage failed.
     */
    fun reloadRegions(): ReloadReport {
        val report = ReloadChain.create()
            .failurePolicy(ReloadFailurePolicy.ABORT)
            .add("flush-stores", Reloadable {
                if (!storage().flushIfDirty()) {
                    throw IllegalStateException("Could not flush regions.yml; live state was kept and reload was aborted.")
                }
            })
            .add("mode-cleanup", Reloadable { cleanupModesForReload() })
            .add("default-files", Reloadable { saveDefaultFiles() })
            .add("baseline", Reloadable { verifyBaselineFiles() })
            .add("config", ConfigReload.bukkitConfig(this))
            .add("authority", Reloadable { configureAuthority() })
            .add("union-provider", Reloadable {
                unions().setPreferred(config.getString("integrations.union-provider", "lands") ?: "lands")
            })
            .add("language", lang())
            .add("templates", Reloadable { logMergedBuiltInTemplates(templates().load()) })
            .add("regions", storage())
            .add("funding-store", fundingStore())
            .add("lifecycle", Reloadable { lifecycle().reconcile() })
            .add("reward-funding", Reloadable {
                rewards().reconcile().filterNot { it.successful }.forEach {
                    log().warn("Reward funding recovery remains pending (${it.code}): ${it.detail}")
                }
            })
            .add("menu-refresh", Reloadable { guiService?.refreshOpenMenus() })
            .add("timers", Reloadable {
                scheduleWatchdog()
                scheduleEffectRefresh()
                scheduleTimerTriggers()
            })
            .add("validate", Reloadable { warnOnValidationIssues() })
            .run()

        for (summary in report.failureSummaries()) {
            log().severe("Regions reload stage failed — $summary")
        }
        if (report.skipped().isNotEmpty()) {
            log().warn("Regions reload skipped stages: ${report.skipped().joinToString(", ")}")
        }
        return report
    }

    private fun cleanupModesForReload() {
        if (!config.getBoolean("safety.cleanup-on-reload", true)) {
            return
        }
        trials().cleanupAll("reload")
        combatModes().cleanupAll("reload")
        roundModes().cleanupAll("reload")
        raceModes().cleanupAll("reload")
        sessions().cleanupAll("reload")
    }

/**
     * 升级安装的 `templates.yml` 里不会有后来新增的内置模板，而 `saveIfMissing` 只在文件缺失时
     * 写入——不补进来的话，新玩法在 GUI 里根本没有创建入口。这里只补进内存并明确告知服主
     * 文件未被改动（PLAN.md §8.5：不覆盖服主内容）。
     */
    private fun logMergedBuiltInTemplates(added: List<String>) {
        if (added.isEmpty()) return
        log().info(
            "Loaded ${added.size} built-in template(s) that are missing from templates.yml: " +
                "${added.joinToString(", ")}. They are available immediately; templates.yml itself was not modified.",
        )
    }

    private fun warnOnValidationIssues() {
        val issues = validation().validateAll(regions().all())
        if (issues.isNotEmpty()) {
            // 只给一个总数时服主无从下手：分出严重程度与涉及的场地，并指明查看详情的命令。
            val errors = issues.count { it.severity == ValidationSeverity.ERROR }
            val regionIds = issues.map { it.regionId }.distinct().sorted()
            log().warn(
                "Regions reloaded with ${issues.size} validation issue(s) " +
                    "($errors error(s), ${issues.size - errors} warning(s)) in ${regionIds.size} region(s): " +
                    "${regionIds.take(10).joinToString(", ")}${if (regionIds.size > 10) ", ..." else ""}. " +
                    "Run /regions validate for details.",
            )
        }
    }

    fun lang(): LanguageManager = languageManager ?: throw IllegalStateException("languageManager not initialized")

    fun storage(): RegionStorage = regionStorage ?: throw IllegalStateException("regionStorage not initialized")

    fun regions(): RegionRegistry = regionRegistry ?: throw IllegalStateException("regionRegistry not initialized")

    fun sources(): RegionSourceRegistry = sourceRegistry ?: throw IllegalStateException("sourceRegistry not initialized")

    fun unions(): UnionProviderRegistry = unionProviderRegistry ?: throw IllegalStateException("unionProviderRegistry not initialized")

    fun modes(): RegionModeRegistry = modeRegistry ?: throw IllegalStateException("modeRegistry not initialized")

    fun matchStore(): MatchStore = matchStore ?: throw IllegalStateException("matchStore not initialized")

    fun combatModes(): CombatModeService = combatModeService ?: throw IllegalStateException("combatModeService not initialized")

    fun raceModes(): RaceModeService = raceModeService ?: throw IllegalStateException("raceModeService not initialized")

    fun roundModes(): RoundModeService = roundModeService ?: throw IllegalStateException("roundModeService not initialized")

    fun flags(): RegionFlagRegistry = flagRegistry ?: throw IllegalStateException("flagRegistry not initialized")

    fun effects(): ScopedEffectService = effectService ?: throw IllegalStateException("effectService not initialized")

    fun actions(): RegionActionRegistry = actionRegistry ?: throw IllegalStateException("actionRegistry not initialized")

    fun conditions(): RegionConditionRegistry = conditionRegistry ?: throw IllegalStateException("conditionRegistry not initialized")

    fun authority(): RegionAuthorityService = authorityService ?: throw IllegalStateException("authorityService not initialized")

    fun audit(): RegionAuditService = auditService ?: throw IllegalStateException("auditService not initialized")

    fun lifecycle(): RegionLifecycleService = lifecycleService ?: throw IllegalStateException("lifecycleService not initialized")

    fun publishing(): RegionPublishingService = publishingService ?: throw IllegalStateException("publishingService not initialized")

    fun overlaps(): RegionOverlapResolver = overlapResolver ?: throw IllegalStateException("overlapResolver not initialized")

    fun capabilities(): CapabilityCatalog = capabilityCatalog ?: throw IllegalStateException("capabilityCatalog not initialized")

    fun sessions(): RegionSessionService = sessionService ?: throw IllegalStateException("sessionService not initialized")

    fun detection(): RegionDetectionService = detectionService ?: throw IllegalStateException("detectionService not initialized")

    fun triggers(): RegionTriggerService = triggerService ?: throw IllegalStateException("triggerService not initialized")

    fun flagRules(): RegionFlagService = flagService ?: throw IllegalStateException("flagService not initialized")

    fun gui(): RegionsGui = guiService ?: throw IllegalStateException("guiService not initialized")

    fun validation(): RegionValidationService = validationService ?: throw IllegalStateException("validationService not initialized")

    fun templates(): RegionTemplateService = templateService ?: throw IllegalStateException("templateService not initialized")

    fun trials(): RegionTrialService = trialService ?: throw IllegalStateException("trialService not initialized")

    fun regionScheduler(): CubexScheduler = cubexScheduler ?: throw IllegalStateException("cubexScheduler not initialized")

    fun rewards(): RewardFundingRuntime = rewardFundingService ?: throw IllegalStateException("rewardFundingService not initialized")

    private fun fundingStore(): RewardFundingStore = rewardFundingStore ?: throw IllegalStateException("rewardFundingStore not initialized")

    private fun registerCommand() {
        val command = RegionsCommand(this)
        lifecycleManager.registerEventHandler(LifecycleEvents.COMMANDS) { event ->
            event.registrar().register(
                "regions",
                "Regions root command.",
                listOf("region", "venue"),
                command,
            )
        }
    }

    /**
     * 比赛进行中额外放行的指令（`modes.allowed-commands`）。
     *
     * 插件自己的根指令不在这里，它们永远放行（否则选手连退赛都做不到）。
     */
    fun matchAllowedCommands(): List<String> = config.getStringList("modes.allowed-commands")

    private fun configureAuthority() {
        authorityService = RegionAuthorityService(
            sources(),
            config.getString("governance.ruler-permission", RegionAuthorityService.RULER_PERMISSION)
                ?: RegionAuthorityService.RULER_PERMISSION,
            config.getString("governance.superadmin-permission", RegionAuthorityService.SUPERADMIN_PERMISSION)
                ?: RegionAuthorityService.SUPERADMIN_PERMISSION,
        )
    }

    private fun verifyCapabilityCatalog() {
        verifyCapabilityKind(CapabilityKind.SOURCE, sources().all().map { it.type }.toSet())
        verifyCapabilityKind(CapabilityKind.MODE, modes().all())
        verifyCapabilityKind(CapabilityKind.FLAG, flags().all())
        verifyCapabilityKind(CapabilityKind.EFFECT, effects().allTypes())
        verifyCapabilityKind(CapabilityKind.ACTION, actions().all())
        verifyCapabilityKind(CapabilityKind.CONDITION, conditions().all())
        verifyCapabilityKind(CapabilityKind.TRIGGER, RegionTrigger.entries.mapTo(LinkedHashSet()) { it.key })
    }

    private fun verifyCapabilityKind(kind: CapabilityKind, runtimeIds: Set<String>) {
        val descriptorIds = capabilities().stableIds(kind)
        check(runtimeIds == descriptorIds) {
            "Capability catalog mismatch for $kind: runtime=$runtimeIds descriptors=$descriptorIds"
        }
    }

    private companion object {
        const val MIN_TIMER_TRIGGER_SECONDS = 5L
    }

    private fun saveDefaultFiles() {
        resourceFiles?.saveIfMissing(
            listOf(
                "config.yml",
                "regions.yml",
                "templates.yml",
                "lang/zh_CN.yml",
                "lang/en_US.yml",
            ),
        )
    }

    /**
     * 把数据基线文件跑一遍 `cubex-config` 的迁移框架。
     *
     * 以前这里只是"版本对不上就抛异常",没有迁移能力。现在版本表仍在 [RegionBaseline]，
     * 但备份、原子写、保存失败回滚与失败报告都由 `MigrationRunner` 负责——
     * 首个公开版本之后要改格式，只需在那边 `addStep(...)`，不用再动这里。
     */
    @Throws(MigrationException::class)
    private fun verifyBaselineFiles() {
        val migrations = MigrationRunner(this)
        for (plan in RegionBaseline.plans()) {
            migrations.run(plan)
        }
    }

    private fun scheduleWatchdog() {
        watchdogTask?.cancel()
        val intervalSeconds = max(1, config.getLong("safety.watchdog-interval-seconds", 3))
        val periodTicks = intervalSeconds * 20L
        watchdogTask = regionScheduler().runGlobalTimer(
            Runnable {
                lifecycle().reconcile()
                detection().updateAllOnline()
                sessions().watchdog()
                // 比赛计时由协调器自己的 1 秒任务驱动；看门狗只是兜底，避免任务被外部取消后卡住判定。
                combatModes().tick()
            },
            periodTicks,
            periodTicks,
        )
    }

    private fun scheduleEffectRefresh() {
        effectRefreshTask?.cancel()
        val periodTicks = max(1L, config.getLong("effects.refresh-interval-ticks", 60L))
        effectRefreshTask = regionScheduler().runGlobalTimer(
            Runnable { effects().refreshAll() },
            periodTicks,
            periodTicks,
        )
    }

    private fun scheduleTimerTriggers() {
        timerTriggerTask?.cancel()
        val intervalSeconds = max(
            MIN_TIMER_TRIGGER_SECONDS,
            config.getLong("safety.timer-trigger-interval-seconds", MIN_TIMER_TRIGGER_SECONDS),
        )
        val periodTicks = intervalSeconds * 20L
        timerTriggerTask = regionScheduler().runGlobalTimer(
            Runnable { triggers().fireTimers() },
            periodTicks,
            periodTicks,
        )
    }

    private fun restoreOnlinePlayersAfterEnable() {
        // 先处理重启前未收尾的比赛：中止半局、逐人恢复装备；离线选手的记录会保留下来，
        // 等他们登录时由 restoreIfPending 继续（PLAN.md §6.2）。
        runCatching { combatModes().recoverPersisted("enable-recovery") }
            .onFailure { log().severe("Failed to recover unfinished matches: ${it.message}") }
        runCatching { roundModes().recoverPersisted("enable-recovery") }
            .onSuccess { if (it > 0) log().warn("Recovered $it interrupted hide-and-seek match(es) after restart.") }
            .onFailure { log().severe("Failed to recover unfinished hide-and-seek matches: ${it.message}") }
        runCatching { raceModes().recoverPersisted("enable-recovery") }
            .onSuccess { if (it > 0) log().warn("Recovered $it interrupted race match(es) after restart.") }
            .onFailure { log().severe("Failed to recover unfinished races: ${it.message}") }
        for (player in server.onlinePlayers.toList()) {
            regionScheduler().runAtEntity(player, Runnable {
                effects().restoreIfPending(player, "enable-recovery")
                combatModes().restoreIfPending(player, "enable-recovery")
                roundModes().restoreIfPending(player, "enable-recovery")
                raceModes().restoreIfPending(player, "enable-recovery")
                detection().updatePlayer(player)
            })
        }
    }

}
