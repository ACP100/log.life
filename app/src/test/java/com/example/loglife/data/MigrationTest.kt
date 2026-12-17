package com.example.loglife.data

import android.content.Context
import android.database.sqlite.SQLiteDatabase
import androidx.test.core.app.ApplicationProvider
import com.google.common.truth.Truth.assertThat
import org.junit.After
import org.junit.Assert.assertThrows
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/**
 * Opens a real v3 database file (the first shipped schema) with the production builder
 * and checks the user's rows survive to the current version.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
class MigrationTest {

    private val context: Context = ApplicationProvider.getApplicationContext()
    private val name = "migration-test.db"

    @After
    fun tearDown() {
        context.deleteDatabase(name)
    }

    /** Schema as Room generated it at version 3 (commit df9c130). */
    private fun createV3(userVersion: Int = 3) {
        SQLiteDatabase.openOrCreateDatabase(context.getDatabasePath(name).apply { parentFile?.mkdirs() }, null).use { db ->
            db.execSQL("CREATE TABLE IF NOT EXISTS `event_types` (`id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL, `name` TEXT NOT NULL, `icon` TEXT NOT NULL, `eventMode` TEXT NOT NULL, `category` TEXT, `showInWidget` INTEGER NOT NULL, `widgetOrder` INTEGER NOT NULL, `createdAt` INTEGER NOT NULL, `updatedAt` INTEGER NOT NULL)")
            db.execSQL("CREATE UNIQUE INDEX IF NOT EXISTS `index_event_types_name` ON `event_types` (`name`)")
            db.execSQL("CREATE TABLE IF NOT EXISTS `event_instances` (`id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL, `eventTypeId` INTEGER NOT NULL, `startTime` INTEGER NOT NULL, `endTime` INTEGER, `note` TEXT, `createdAt` INTEGER NOT NULL, `updatedAt` INTEGER NOT NULL, FOREIGN KEY(`eventTypeId`) REFERENCES `event_types`(`id`) ON UPDATE NO ACTION ON DELETE CASCADE )")
            db.execSQL("CREATE INDEX IF NOT EXISTS `index_event_instances_startTime` ON `event_instances` (`startTime`)")
            db.execSQL("CREATE INDEX IF NOT EXISTS `index_event_instances_eventTypeId` ON `event_instances` (`eventTypeId`)")
            db.execSQL("INSERT INTO event_types VALUES (7, 'Gym', 'fitness', 'DURATION', 'Health', 1, 2, 100, 100)")
            db.execSQL("INSERT INTO event_instances VALUES (42, 7, 1000, 2000, 'leg day', 100, 100)")
            db.version = userVersion
        }
    }

    @Test
    fun `v3 data survives migration to the current version`() {
        createV3()
        val room = LogLifeDatabase.buildDatabase(context, name)
        try {
            // Opening runs 3->4->5 and Room's schema validation; a bad migration throws here.
            val db = room.openHelper.writableDatabase
            db.query("SELECT name, category, widgetOrder, pinned, archived, color FROM event_types WHERE id = 7").use { c ->
                assertThat(c.moveToFirst()).isTrue()
                assertThat(c.getString(0)).isEqualTo("Gym")
                assertThat(c.getString(1)).isEqualTo("Health")
                assertThat(c.getInt(2)).isEqualTo(2)
                assertThat(c.getInt(3)).isEqualTo(0)
                assertThat(c.getInt(4)).isEqualTo(0)
                assertThat(c.isNull(5)).isTrue()
            }
            db.query("SELECT eventTypeId, startTime, endTime, note, planId FROM event_instances WHERE id = 42").use { c ->
                assertThat(c.moveToFirst()).isTrue()
                assertThat(c.getLong(0)).isEqualTo(7)
                assertThat(c.getLong(1)).isEqualTo(1000)
                assertThat(c.getLong(2)).isEqualTo(2000)
                assertThat(c.getString(3)).isEqualTo("leg day")
                assertThat(c.isNull(4)).isTrue()
            }
            db.query("SELECT COUNT(*) FROM notes").use { c -> c.moveToFirst(); assertThat(c.getInt(0)).isEqualTo(0) }
            db.query("SELECT COUNT(*) FROM plans").use { c -> c.moveToFirst(); assertThat(c.getInt(0)).isEqualTo(0) }
        } finally {
            room.close()
        }
    }

    @Test
    fun `a version with no migration path fails loudly and keeps the data`() {
        createV3(userVersion = 2)
        val room = LogLifeDatabase.buildDatabase(context, name)
        try {
            assertThrows(IllegalStateException::class.java) { room.openHelper.writableDatabase }
        } finally {
            room.close()
        }
        SQLiteDatabase.openDatabase(context.getDatabasePath(name).path, null, SQLiteDatabase.OPEN_READONLY).use { db ->
            db.rawQuery("SELECT COUNT(*) FROM event_instances", null).use { c ->
                c.moveToFirst()
                assertThat(c.getInt(0)).isEqualTo(1)
            }
        }
    }
}
