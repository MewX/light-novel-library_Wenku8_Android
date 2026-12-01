package org.mewx.wenku8.data.donor

/**
 * Individual icon units in the classic star -> moon -> sun -> crown progression.
 */
enum class DonorEmblemKind {
    CROWN,
    SUN,
    MOON,
    STAR,
}

/**
 * Visual theme tier determined by the supporter's highest unlocked emblem in the base-3 system.
 */
enum class DonorVisualTier {
    STAR,
    MOON,
    SUN,
    CROWN,
}

/**
 * Base-3 (`3-to-1`) emblem decomposition of a supporter's cumulative `serverCount`:
 * - `1` Server  = 1 Star
 * - `3` Servers = 1 Moon
 * - `9` Servers = 1 Sun
 * - `27` Servers = 1 Crown
 */
data class DonorBadgeRank(
    val serverCount: Int,
    val crowns: Int,
    val suns: Int,
    val moons: Int,
    val stars: Int,
) {
    /** Highest unlocked emblem tier, driving the collector pass visual theme. */
    val highestTier: DonorVisualTier
        get() = when {
            crowns > 0 -> DonorVisualTier.CROWN
            suns > 0 -> DonorVisualTier.SUN
            moons > 0 -> DonorVisualTier.MOON
            else -> DonorVisualTier.STAR
        }

    /** True when the crown count should collapse into a compact `×N` badge to keep rows bounded. */
    val useCompactCrownCounter: Boolean
        get() = crowns > MAX_INLINE_CROWNS

    /** Flat ordered emblem list (highest rank first) for inline rendering when `!useCompactCrownCounter`. */
    fun toOrderedEmblems(): List<DonorEmblemKind> = buildList {
        repeat(crowns.coerceAtMost(MAX_INLINE_CROWNS)) { add(DonorEmblemKind.CROWN) }
        repeat(suns) { add(DonorEmblemKind.SUN) }
        repeat(moons) { add(DonorEmblemKind.MOON) }
        repeat(stars) { add(DonorEmblemKind.STAR) }
    }

    /** Remaining lower-tier emblems displayed alongside a compact `×N` crown pill. */
    fun toNonCrownEmblems(): List<DonorEmblemKind> = buildList {
        repeat(suns) { add(DonorEmblemKind.SUN) }
        repeat(moons) { add(DonorEmblemKind.MOON) }
        repeat(stars) { add(DonorEmblemKind.STAR) }
    }

    val isEmpty: Boolean
        get() = crowns == 0 && suns == 0 && moons == 0 && stars == 0

    companion object {
        const val RADIX: Int = 3
        const val SERVERS_PER_STAR: Int = 1
        const val SERVERS_PER_MOON: Int = RADIX // 3
        const val SERVERS_PER_SUN: Int = RADIX * RADIX // 9
        const val SERVERS_PER_CROWN: Int = RADIX * RADIX * RADIX // 27
        const val MAX_INLINE_CROWNS: Int = 4

        fun fromServerCount(serverCount: Int): DonorBadgeRank {
            val clamped = serverCount.coerceAtLeast(0)
            var remaining = clamped
            val crowns = remaining / SERVERS_PER_CROWN
            remaining %= SERVERS_PER_CROWN
            val suns = remaining / SERVERS_PER_SUN
            remaining %= SERVERS_PER_SUN
            val moons = remaining / SERVERS_PER_MOON
            val stars = remaining % SERVERS_PER_MOON
            return DonorBadgeRank(
                serverCount = clamped,
                crowns = crowns,
                suns = suns,
                moons = moons,
                stars = stars,
            )
        }
    }
}
