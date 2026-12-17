package com.example.loglife.data.backup

import android.content.Context
import android.net.Uri
import androidx.room.withTransaction
import com.example.loglife.data.LogLifeDatabase
import com.example.loglife.data.model.PlanStatus
import com.example.loglife.notifications.PlanReminders
import com.example.loglife.notifications.SessionSurfaces
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.ByteArrayOutputStream
import javax.inject.Inject
import javax.inject.Singleton

/** Export, restore and wipe: the whole-database operations behind Settings → Data. */
@Singleton
class BackupRepository @Inject constructor(
    @ApplicationContext private val context: Context,
    private val database: LogLifeDatabase
) {
    enum class Format(val mimeType: String, val extension: String) {
        CSV("text/csv", "csv"),
        JSON("application/json", "json"),
    }

    private suspend fun snapshot() = database.withTransaction {
        BackupData(
            eventTypes = database.eventTypeDao().getAllEventTypes(),
            logs = database.eventInstanceDao().getAll(),
            notes = database.noteDao().getAll(),
            plans = database.planDao().getAll(),
        )
    }

    /** Writes the export to a document the user picked. */
    suspend fun export(uri: Uri, format: Format) = withContext(Dispatchers.IO) {
        val data = snapshot()
        val text = when (format) {
            Format.CSV -> BackupCodec.toCsv(data)
            Format.JSON -> BackupCodec.toJson(data, System.currentTimeMillis())
        }
        val stream = try {
            context.contentResolver.openOutputStream(uri, "wt")
        } catch (_: Exception) {
            context.contentResolver.openOutputStream(uri, "w")
        } ?: error("Couldn't open the file")
        stream.use { it.write(text.toByteArray()) }
    }

    /** Reads and checks a backup without touching the database. */
    suspend fun read(uri: Uri): BackupData = withContext(Dispatchers.IO) {
        val text = context.contentResolver.openInputStream(uri)?.use { input ->
            val out = ByteArrayOutputStream()
            val buf = ByteArray(8192)
            var total = 0
            while (true) {
                val n = input.read(buf)
                if (n <= 0) break
                total += n
                if (total > MAX_BACKUP_BYTES) throw BackupFormatException("This backup file is too large to restore.")
                out.write(buf, 0, n)
            }
            out.toString(Charsets.UTF_8.name())
        } ?: throw BackupFormatException("Couldn't open the file.")
        BackupCodec.fromJson(text)
    }

    /** Replaces everything on this phone with [data], in one transaction. */
    suspend fun restore(data: BackupData) = withContext(Dispatchers.IO) {
        val existingPlans = database.planDao().getAll()
        database.withTransaction {
            database.eventInstanceDao().deleteAll()
            database.eventTypeDao().deleteAll()
            database.eventTypeDao().insertAll(data.eventTypes)
            database.eventInstanceDao().insertAll(data.logs)
            if (data.notes.isNotEmpty()) database.noteDao().insertAll(data.notes)
            if (data.plans.isNotEmpty()) database.planDao().insertAll(data.plans)
        }
        existingPlans.forEach { PlanReminders.cancel(context, it.id) }
        val now = System.currentTimeMillis()
        data.plans.filter { it.status == PlanStatus.PENDING && it.plannedAt >= now }.forEach {
            PlanReminders.schedule(context, it, now)
        }
        SessionSurfaces.sync(context)
    }

    suspend fun deleteEverything() = withContext(Dispatchers.IO) {
        val existingPlans = database.planDao().getAll()
        database.withTransaction {
            database.eventInstanceDao().deleteAll()
            database.eventTypeDao().deleteAll()
        }
        existingPlans.forEach { PlanReminders.cancel(context, it.id) }
        SessionSurfaces.sync(context)
    }

    fun suggestedFileName(format: Format, now: java.time.LocalDate = java.time.LocalDate.now()) =
        "loglife-$now.${format.extension}"

    companion object {
        private const val MAX_BACKUP_BYTES = 25 * 1024 * 1024 // 25 MB
    }
}
