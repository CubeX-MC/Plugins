package org.cubexmc.regions.config

import org.cubexmc.config.MigrationPlan

/** 一个受版本管理的数据文件及其当前基线版本。 */
data class BaselineFile(
    val path: String,
    val versionKey: String,
    val version: Int,
)

/**
 * Regions 的数据基线：首个公开版本之后，这里的版本号就是**对外契约**，
 * 任何格式变化都必须同时在对应的 [MigrationPlan] 里加一条迁移步骤（见 `PLAN.md` §5.2）。
 *
 * 这里只保留版本表；迁移的执行、备份、回滚与报告都交给 `cubex-config` 的 `MigrationRunner`——
 * 此前 Regions 自己只做"版本对不上就报错"的校验，没有任何迁移能力。
 */
object RegionBaseline {

    val files: List<BaselineFile> = listOf(
        BaselineFile("config.yml", "config-version", 4),
        BaselineFile("regions.yml", "regions-version", 4),
        BaselineFile("templates.yml", "templates-version", 2),
        BaselineFile("lang/zh_CN.yml", "lang-version", 13),
        BaselineFile("lang/en_US.yml", "lang-version", 13),
    )

    /**
     * 每个基线文件一份迁移计划。
     *
     * 语言文件带 6→7（[LangV6ToV7Step]：模板确认 GUI 补键、拆 `create-hint`）与
     * 7→8（[LangV7ToV8Step]：把 v7 之后新增的 `labels.*`／`errors.*` 等叶子键按同语言内置文本补齐）
     * 至 12→13（[LangV12ToV13Step]：帮助改为每条指令一个键）的完整语言链，以及模板 1→2 步骤；其余文件无步骤——首发基线就是起点。
     * 缺版本键的文件按 [BaselineFile.version] 补写（首发基线本身），版本更旧的文件因为没有
     * 可用步骤而失败，但现在带备份、回滚与 `MigrationReport`，服主能看清是哪个文件卡住了。
     *
     * 以后改格式：把版本号 +1，并在这里 `addStep(...)`。
     */
    fun plans(): List<MigrationPlan> =
        files.map { baseline ->
            val plan = MigrationPlan.yaml("Regions ${baseline.path}", baseline.path)
                .versionKey(baseline.versionKey)
                .missingVersion(baseline.version)
                .targetVersion(baseline.version)
            if (baseline.versionKey == "lang-version") {
                val locale = baseline.path.substringAfterLast('/').removeSuffix(".yml")
                plan.addStep(LangV6ToV7Step(locale))
                plan.addStep(LangV7ToV8Step(locale))
                plan.addStep(LangV8ToV9Step(locale))
                plan.addStep(LangV9ToV10Step(locale))
                plan.addStep(LangV10ToV11Step(locale))
                plan.addStep(LangV11ToV12Step(locale))
                plan.addStep(LangV12ToV13Step(locale))
            }
            if (baseline.path == "templates.yml") {
                plan.addStep(TemplatesV1ToV2Step())
            }
            plan
        }
}
