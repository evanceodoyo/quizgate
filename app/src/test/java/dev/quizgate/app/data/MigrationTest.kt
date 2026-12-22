package dev.quizgate.app.data

import androidx.room.testing.MigrationTestHelper
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

/** Version 1 installs keep their data when the block log is added. */
@RunWith(AndroidJUnit4::class)
class MigrationTest {
    @get:Rule
    val helper = MigrationTestHelper(InstrumentationRegistry.getInstrumentation(), AppDatabase::class.java)

    @Test
    fun version1To2KeepsLockedApps() {
        helper.createDatabase("m.db", 1).use {
            it.execSQL("INSERT INTO locked_apps (package_name, added_at) VALUES ('com.app', 1)")
        }
        helper.runMigrationsAndValidate("m.db", 2, true).use { db ->
            db.query("SELECT COUNT(*) FROM locked_apps").use { c -> c.moveToFirst(); assertEquals(1, c.getInt(0)) }
            db.execSQL("INSERT INTO gate_events (package_name, at, kind) VALUES ('com.app', 5, 'SHOWN')")
            db.query("SELECT COUNT(*) FROM gate_events").use { c -> c.moveToFirst(); assertEquals(1, c.getInt(0)) }
        }
    }
}
