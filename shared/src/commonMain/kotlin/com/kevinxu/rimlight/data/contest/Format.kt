package com.kevinxu.rimlight.data.contest

import androidx.compose.runtime.Immutable
import kotlinx.serialization.Serializable

/** How the main stage is played. */
enum class Stage(val label: String) {
    Single("单败淘汰"),
    Double("双败淘汰"),
    Groups("小组循环"),
    Swiss("瑞士轮"),
    ;

    val isKnockout: Boolean get() = this == Single || this == Double
}

/** Who meets whom at first. */
enum class Seeding(val label: String) {
    Qualifier("刷分赛"),
    Random("抽签"),
    Entry("报名顺序"),
}

/** Which attempts count in the qualifier. */
enum class QualifyBy(val label: String, val note: String) {
    BestCredit("最好的一局", "一局里连着打完全部指定曲，取合计最高的一局"),
    BestEach("每首各取最好", "每首指定曲各取最高的一次"),
}

/** What the numbers in the result of a match are. */
enum class DecideBy(val label: String) {
    Total("总达成率"),
    Songs("胜出曲数"),
}

/** Matches that share a rule for their songs. */
enum class RoundKind(val label: String) {
    Table("循环与瑞士轮"),
    Early("前期轮次"),
    Semifinal("半决赛"),
    Final("决赛"),
    Losers("败者组"),
    Junior("初级组"),
}

enum class SongSource(val label: String, val note: String) {
    Library("曲库随机", "从曲库里这个等级的谱面中抽"),
    Pool("曲池随机", "从主办方的曲池里抽"),
    Picks("各选一首", "两位选手先后从曲池里选，超过两首的部分由曲池补抽"),
    Machine("机台随机", "在机台上抽，之后记下来"),
    Host("主办方指定", "由主办方决定"),
    ;

    val usesPool: Boolean get() = this == Pool || this == Picks

    /** Whether the app draws any of the songs. */
    val isDrawn: Boolean get() = this == Library || usesPool
}

/** [count] songs for every match of a kind. Any [level] will do if there is none, and the first pool if no [pool] is named. */
@Immutable
@Serializable
data class SongRule(val level: String?, val count: Int, val source: SongSource, val pool: Int? = null)

/** All that is settled before an event starts, and does not change afterwards. */
@Immutable
@Serializable
data class Format(
    val seeding: Seeding = Seeding.Qualifier,
    /** The levels with a song in the qualifier. */
    val qualifierLevels: List<String> = listOf("12", "13", "13+"),
    val qualifyBy: QualifyBy = QualifyBy.BestEach,
    /** Players in the main stage, or 0 for all. */
    val mainSize: Int = 8,
    val stage: Stage = Stage.Single,
    /** What follows groups or Swiss rounds. */
    val knockout: Stage = Stage.Single,
    val groups: Int = 4,
    val perGroup: Int = 2,
    val swissRounds: Int = 5,
    /** Players that go on to the knockout after the Swiss rounds, or 0 to end with the table. */
    val swissCut: Int = 8,
    val thirdPlace: Boolean = true,
    /** Whoever comes from the losers' side has to win the grand final twice. */
    val finalReset: Boolean = false,
    /** Those who miss the main stage play among themselves. */
    val junior: Boolean = false,
    val decideBy: DecideBy = DecideBy.Total,
    val rules: Map<RoundKind, SongRule> = emptyMap(),
) {
    fun rule(kind: RoundKind): SongRule = rules[kind] ?: DefaultRules.getValue(kind)

    val knockoutKind: Stage get() = if (stage.isKnockout) stage else knockout

    val hasKnockout: Boolean get() = stage != Stage.Swiss || swissCut > 0

    val usedKinds: List<RoundKind>
        get() = buildList {
            if (!stage.isKnockout) add(RoundKind.Table)
            if (hasKnockout) {
                add(RoundKind.Early)
                add(RoundKind.Semifinal)
                add(RoundKind.Final)
                if (knockoutKind == Stage.Double) add(RoundKind.Losers)
            }
            if (junior && mainSize > 0) add(RoundKind.Junior)
        }

    /** How many of so many [seeded] players are in the main stage. A single one left over comes along. */
    fun mainCount(seeded: Int): Int {
        val size = if (mainSize <= 0) seeded else minOf(mainSize, seeded)
        return if (seeded - size == 1) seeded else size
    }

    /** Why so many [seeded] players cannot play this, or null if they can. */
    fun problem(seeded: Int): String? {
        if (seeding == Seeding.Qualifier && qualifierLevels.isEmpty()) return "刷分赛至少要有一首指定曲"
        if (seeded < LEAST_PLAYERS) return "至少需要 $LEAST_PLAYERS 名选手"
        val main = mainCount(seeded)
        return when {
            main < LEAST_PLAYERS -> "正赛至少需要 $LEAST_PLAYERS 名选手"
            stage == Stage.Groups -> when {
                main < groups * 2 -> "$main 名选手分不成 $groups 组，每组至少 2 人"
                perGroup >= main / groups -> "每组晋级的人数要少于每组的人数"
                else -> null
            }
            stage == Stage.Swiss -> when {
                swissRounds >= main -> "瑞士轮的轮数要少于 $main 名选手"
                swissCut > main -> "晋级的人数不能多于 $main 名选手"
                else -> null
            }
            else -> null
        }
    }

    val summary: String
        get() = buildList {
            add(if (seeding == Seeding.Qualifier) "刷分赛 ${qualifierLevels.size} 首" else seeding.label)
            val who = if (mainSize <= 0) "全部选手" else "前 $mainSize 名"
            add(
                when (stage) {
                    Stage.Groups -> "${who}分 $groups 组，每组前 $perGroup 名进${knockout.label}"
                    Stage.Swiss -> "$who$swissRounds 轮瑞士轮" + if (swissCut > 0) "，前 $swissCut 名进${knockout.label}" else ""
                    else -> who + stage.label
                },
            )
            if (junior && mainSize > 0) add("其余进初级组")
        }.joinToString(" · ")

    companion object {
        const val LEAST_PLAYERS = 4
        const val MOST_SONGS = 5

        val Levels = listOf("11", "11+", "12", "12+", "13", "13+", "14", "14+", "15")

        private val DefaultRules = mapOf(
            RoundKind.Table to SongRule("13", 1, SongSource.Library),
            RoundKind.Early to SongRule("13", 2, SongSource.Library),
            RoundKind.Semifinal to SongRule("13+", 2, SongSource.Library),
            RoundKind.Final to SongRule("14", 3, SongSource.Library),
            RoundKind.Losers to SongRule("13", 2, SongSource.Library),
            RoundKind.Junior to SongRule("12+", 1, SongSource.Machine),
        )

        /** What events are mostly like, the usual one in an arcade first. */
        val Presets: List<Pair<String, Format>> = listOf(
            "店内八强" to Format(qualifyBy = QualifyBy.BestCredit),
            "双败十二强" to Format(mainSize = 12, stage = Stage.Double, junior = true),
            "小组赛" to Format(mainSize = 16, stage = Stage.Groups, junior = true),
            "瑞士轮" to Format(mainSize = 0, stage = Stage.Swiss),
        )
    }
}
