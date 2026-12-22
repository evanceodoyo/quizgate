package dev.lockfeed.app.quiz

import java.time.LocalDate

/**
 * Time sources. Unlocks and cooldowns use elapsed realtime plus the boot count, so moving the
 * phone's clock can't extend them. Display times and calendar days use the wall clock.
 */
interface DeviceClock {
    fun wallMillis(): Long
    fun elapsedMillis(): Long
    fun bootCount(): Int
    fun today(): LocalDate
}
