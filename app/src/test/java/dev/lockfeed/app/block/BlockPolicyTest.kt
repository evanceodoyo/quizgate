package dev.lockfeed.app.block

import org.junit.Assert.assertEquals
import org.junit.Test

class BlockPolicyTest {
    private val locked = setOf("com.locked", "com.other")

    private fun decide(pkg: String, unlocks: Map<String, Unlock> = emptyMap(), now: Long = 10_000, boot: Int = 3, exit: HomeExit? = null) =
        BlockPolicy.decide(pkg, locked, unlocks, now, boot, exit)

    @Test
    fun unlockedPackageIsAllowed() = assertEquals(BlockDecision.Allow, decide("com.free"))

    @Test
    fun lockedPackageIsGated() = assertEquals(BlockDecision.Gate, decide("com.locked"))

    @Test
    fun validUnlockAllowsUntilExpiry() =
        assertEquals(BlockDecision.AllowUntil(20_000), decide("com.locked", mapOf("com.locked" to Unlock(20_000, 3))))

    @Test
    fun unlockCoversOnlyItsApp() =
        assertEquals(BlockDecision.Gate, decide("com.other", mapOf("com.locked" to Unlock(20_000, 3))))

    @Test
    fun expiredUnlockGates() =
        assertEquals(BlockDecision.Gate, decide("com.locked", mapOf("com.locked" to Unlock(9_000, 3))))

    @Test
    fun unlockFromAnotherBootGates() =
        assertEquals(BlockDecision.Gate, decide("com.locked", mapOf("com.locked" to Unlock(20_000, 2))))

    @Test
    fun recentHomeExitSuppressesLateEvent() {
        assertEquals(BlockDecision.Allow, decide("com.locked", exit = HomeExit("com.locked", 9_700)))
        assertEquals(BlockDecision.Gate, decide("com.locked", exit = HomeExit("com.locked", 9_400)))
        assertEquals(BlockDecision.Gate, decide("com.other", exit = HomeExit("com.locked", 9_900)))
    }
}
