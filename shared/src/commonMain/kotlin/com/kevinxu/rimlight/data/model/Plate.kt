package com.kevinxu.rimlight.data.model

import com.kevinxu.rimlight.data.model.GameVersion.*

/*
 * The name plates the game gives for a whole version, and what counts for them. The rules, the songs that are left out
 * and the numbers of the pictures come from the list at https://maimai.lxns.net/api/v0/maimai/plate/list?required=true
 */

/** What a chart can still lack. The plates are named after all but the first. */
enum class Goal(
    /** How it is called on a plate. */
    val plate: String,
    val requirement: String,
) {
    Played("", "已玩"),
    Clear("霸者", "80%"),
    FullCombo("极", "FC"),
    Sss("将", "SSS"),
    AllPerfect("神", "AP"),
    FullSyncDx("舞舞", "FDX"),
    ;

    fun isMetBy(record: Record?): Boolean = record != null && when (this) {
        Played -> true
        Clear -> record.achievements >= Rank.A.minAchievement
        FullCombo -> record.comboLabel != null
        Sss -> record.achievements >= Rank.SSS.minAchievement
        AllPerfect -> record.isAllPerfect
        FullSyncDx -> record.fs == "fsd" || record.fs == "fsdp"
    }
}

/** The plates of a version. They are given for all of its charts from BASIC to MASTER. */
enum class PlateSet(
    /** What the plates are called after. Where a version is two in Japan, there are plates for both, on the same terms. */
    val names: List<String>,
    val versions: List<GameVersion>,
    /** Number of the first picture for each of [names]; the others follow in the order of [goals]. They come with the app. */
    private val pictures: List<Int>,
    val goals: List<Goal> = listOf(Goal.FullCombo, Goal.Sss, Goal.AllPerfect, Goal.FullSyncDx),
) {
    /** The first two versions count as one, and have no plate for SSS. */
    First(listOf("真"), listOf(MAIMAI, MAIMAI_PLUS), listOf(6101), listOf(Goal.FullCombo, Goal.AllPerfect, Goal.FullSyncDx)),
    Green("超", GREEN, 6104),
    GreenPlus("檄", GREEN_PLUS, 6108),
    Orange("橙", ORANGE, 6112),
    OrangePlus("晓", ORANGE_PLUS, 6116),
    Pink("桃", PINK, 6120),
    PinkPlus("樱", PINK_PLUS, 6124),
    Murasaki("紫", MURASAKI, 6128),
    MurasakiPlus("堇", MURASAKI_PLUS, 6132),
    Milk("白", MILK, 6136),
    MilkPlus("雪", MILK_PLUS, 6140),
    Finale("辉", FINALE, 6144),

    /** Everything up to FiNALE once more, with some of the Re:MASTER charts. */
    UpToFinale(
        listOf("舞"),
        GameVersion.entries.filter { it <= FINALE },
        listOf(6148),
        listOf(Goal.Clear, Goal.FullCombo, Goal.Sss, Goal.AllPerfect, Goal.FullSyncDx),
    ),
    Dx(listOf("熊", "华"), listOf(DX), listOf(55101, 109101)),
    Dx2021(listOf("爽", "煌"), listOf(DX2021), listOf(159101, 209101)),
    Dx2022(listOf("宙", "星"), listOf(DX2022), listOf(259101, 309101)),
    Dx2023(listOf("祭", "祝"), listOf(DX2023), listOf(359101, 409101)),
    Dx2024(listOf("双", "宴"), listOf(DX2024), listOf(459101, 509101)),
    Dx2025("镜", DX2025, 559101),
    Dx2026("彩", DX2026, 609101),

    /** Its plates are not out yet. */
    Dx2027(emptyList(), listOf(DX2027), emptyList()),
    ;

    constructor(name: String, version: GameVersion, picture: Int) : this(listOf(name), listOf(version), listOf(picture))

    /** Tells the sets apart in the settings. The one for a single version has the title of that. */
    val key: String get() = if (this == UpToFinale) "舞" else versions.first().title

    /** Short name of the versions. */
    val label: String
        get() = when (this) {
            First -> "初代、PLUS"
            UpToFinale -> "FiNALE 及以前"
            else -> versions.single().shortTitle
        }

    /** What the plates for [goal] are called, "双将" for one. */
    fun titles(goal: Goal): List<String> = when {
        goal == Goal.Clear -> listOf(goal.plate)
        names.isEmpty() -> listOf("$label ${goal.plate}")
        else -> names.map { it + goal.plate }
    }

    fun pictures(goal: Goal): List<Int> = pictures.map { it + goals.indexOf(goal) }

    fun isSongCounted(song: Song): Boolean = !song.isUtage && song.id !in NOT_COUNTED && !(this == First && song.id == JINGLE_BELLS)

    fun isCounted(song: Song, chart: Chart): Boolean =
        isSongCounted(song) && (chart.difficulty <= Difficulty.MASTER || this == UpToFinale && song.id in REMASTERS_UP_TO_FINALE)

    companion object {
        /** The set with this [PlateSet.key], or the one that a version with this title belongs to. */
        fun of(key: String): PlateSet? = entries.firstOrNull { it.key == key } ?: GameVersion.of(key)?.let(::of)

        fun of(version: GameVersion): PlateSet = entries.first { version in it.versions }

        /** Songs that no plate asks for, although they belong to one of its versions. */
        private val NOT_COUNTED = setOf(
            44, 146, 185, 189, 190, 281, 341, 419, 451, 455, 460, 524, 687, 688, 712, 731, 792, 853,
            10146, 11213, 11253, 11267,
        )

        /** Is not asked for with its own version, but with everything up to FiNALE it is. */
        private const val JINGLE_BELLS = 70

        /** The only Re:MASTER charts any plate asks for. */
        private val REMASTERS_UP_TO_FINALE = setOf(
            17, 22, 23, 24, 58, 61, 62, 65, 66, 70, 71, 80, 81, 100, 107, 143, 145, 198, 200, 204, 226, 227, 247, 255, 256,
            265, 266, 282, 295, 296, 299, 301, 310, 312, 365, 414, 496, 513, 532, 589, 741, 756, 759, 763, 777, 793, 799,
            803, 806, 809, 812, 816, 818, 820, 825, 830, 833, 834, 838,
        )
    }
}
