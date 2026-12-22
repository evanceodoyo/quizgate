package dev.lockfeed.app.block

/** An active unlock, timed against elapsed realtime in one boot. */
data class Unlock(val expiresElapsed: Long, val bootCount: Int) {
    fun isValid(nowElapsed: Long, currentBootCount: Int) =
        bootCount == currentBootCount && expiresElapsed > nowElapsed
}

/** The gate sent the user Home from [packageName] at [atElapsed]. */
data class HomeExit(val packageName: String, val atElapsed: Long)

sealed interface BlockDecision {
    data object Allow : BlockDecision
    data class AllowUntil(val expiresElapsed: Long) : BlockDecision
    data object Gate : BlockDecision
}

/** Decides what happens when [packageName] comes to the front. A pure function. */
object BlockPolicy {
    const val HOME_EXIT_GRACE_MS = 500L

    fun decide(
        packageName: String,
        locked: Set<String>,
        unlocks: Map<String, Unlock>,
        nowElapsed: Long,
        bootCount: Int,
        lastHomeExit: HomeExit?,
    ): BlockDecision {
        if (packageName !in locked) return BlockDecision.Allow
        val unlock = unlocks[packageName]
        if (unlock != null && unlock.isValid(nowElapsed, bootCount)) {
            return BlockDecision.AllowUntil(unlock.expiresElapsed)
        }
        if (lastHomeExit != null &&
            lastHomeExit.packageName == packageName &&
            nowElapsed - lastHomeExit.atElapsed in 0 until HOME_EXIT_GRACE_MS
        ) {
            return BlockDecision.Allow
        }
        return BlockDecision.Gate
    }
}
