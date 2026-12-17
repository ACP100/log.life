package com.example.loglife.data.backup

import com.example.loglife.data.model.EventInstance
import com.example.loglife.data.model.EventMode
import com.example.loglife.data.model.EventType
import com.example.loglife.data.model.Note
import com.example.loglife.data.model.Plan
import com.example.loglife.data.model.PlanStatus
import org.json.JSONArray
import org.json.JSONObject
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter

/** Everything a backup holds: event types, logs, notes, and plans. */
data class BackupData(
    val eventTypes: List<EventType>,
    val logs: List<EventInstance>,
    val notes: List<Note> = emptyList(),
    val plans: List<Plan> = emptyList()
)

class BackupFormatException(message: String) : Exception(message)

/**
 * Export / restore formats. JSON is the backup (it round-trips through
 * [fromJson]); CSV is a read-only export of the logs for spreadsheets.
 */
object BackupCodec {

    const val FORMAT = "log.life-backup"
    const val VERSION = 2

    fun toJson(data: BackupData, exportedAt: Long): String {
        val types = JSONArray()
        data.eventTypes.forEach { t ->
            types.put(
                JSONObject()
                    .put("id", t.id)
                    .put("name", t.name)
                    .put("icon", t.icon)
                    .put("mode", t.eventMode.name)
                    .put("category", t.category ?: JSONObject.NULL)
                    .put("showInWidget", t.showInWidget)
                    .put("widgetOrder", t.widgetOrder)
                    .put("color", t.color ?: JSONObject.NULL)
                    .put("pinned", t.pinned)
                    .put("archived", t.archived)
                    .put("createdAt", t.createdAt)
                    .put("updatedAt", t.updatedAt)
            )
        }
        val logs = JSONArray()
        data.logs.forEach { l ->
            logs.put(
                JSONObject()
                    .put("id", l.id)
                    .put("eventTypeId", l.eventTypeId)
                    .put("start", l.startTime)
                    .put("end", l.endTime ?: JSONObject.NULL)
                    .put("note", l.note ?: JSONObject.NULL)
                    .put("planId", l.planId ?: JSONObject.NULL)
                    .put("createdAt", l.createdAt)
                    .put("updatedAt", l.updatedAt)
            )
        }
        val notes = JSONArray()
        data.notes.forEach { n ->
            notes.put(
                JSONObject()
                    .put("id", n.id)
                    .put("logId", n.logId)
                    .put("createdAt", n.createdAt)
                    .put("text", n.text)
            )
        }
        val plans = JSONArray()
        data.plans.forEach { p ->
            plans.put(
                JSONObject()
                    .put("id", p.id)
                    .put("eventId", p.eventId)
                    .put("plannedAt", p.plannedAt)
                    .put("remindOffsetMin", p.remindOffsetMin ?: JSONObject.NULL)
                    .put("repeatDays", JSONArray(p.repeatDays))
                    .put("status", p.status.name)
                    .put("startedLogId", p.startedLogId ?: JSONObject.NULL)
                    .put("createdAt", p.createdAt)
            )
        }
        return JSONObject()
            .put("format", FORMAT)
            .put("version", VERSION)
            .put("exportedAt", exportedAt)
            .put("eventTypes", types)
            .put("logs", logs)
            .put("notes", notes)
            .put("plans", plans)
            .toString(2)
    }

    /** Parses a backup made by [toJson]; throws [BackupFormatException] on anything else. */
    fun fromJson(text: String): BackupData {
        val root = try {
            JSONObject(text)
        } catch (e: Exception) {
            throw BackupFormatException("This file isn't a log.life backup.")
        }
        if (root.optString("format") != FORMAT) throw BackupFormatException("This file isn't a log.life backup.")
        val version = root.optInt("version", 0)
        if (version <= 0) throw BackupFormatException("This file isn't a log.life backup.")
        if (version > VERSION) throw BackupFormatException("This backup is from a newer version of log.life.")
        try {
            val types = root.getJSONArray("eventTypes").objects().map { o ->
                val id = o.getLong("id")
                require(id > 0) { "Invalid event type id" }
                EventType(
                    id = id,
                    name = o.getString("name"),
                    icon = o.optString("icon", "event"),
                    eventMode = EventMode.valueOf(o.getString("mode")),
                    category = o.optStringOrNull("category"),
                    showInWidget = o.optBoolean("showInWidget", false),
                    widgetOrder = o.optInt("widgetOrder", 0),
                    color = o.optStringOrNull("color"),
                    pinned = o.optBoolean("pinned", false),
                    archived = o.optBoolean("archived", false),
                    createdAt = o.optLong("createdAt", 0L),
                    updatedAt = o.optLong("updatedAt", 0L),
                )
            }
            val typeIds = types.map { it.id }.toSet()
            require(typeIds.size == types.size) { "Duplicate event type ids" }
            require(types.map { it.name }.toSet().size == types.size) { "Duplicate event type names" }

            val logs = root.getJSONArray("logs").objects().map { o ->
                val id = o.getLong("id")
                val start = o.getLong("start")
                val end = if (!o.has("end") || o.isNull("end")) null else o.getLong("end")
                require(id > 0) { "Invalid log id" }
                require(end == null || end >= start) { "Log end before start" }
                EventInstance(
                    id = id,
                    eventTypeId = o.getLong("eventTypeId"),
                    startTime = start,
                    endTime = end,
                    note = o.optStringOrNull("note"),
                    planId = if (!o.has("planId") || o.isNull("planId")) null else o.getLong("planId"),
                    createdAt = o.optLong("createdAt", 0L),
                    updatedAt = o.optLong("updatedAt", 0L),
                )
            }.filter { it.eventTypeId in typeIds }
            val logIds = logs.map { it.id }.toSet()
            require(logIds.size == logs.size) { "Duplicate log ids" }

            val notes = root.optJSONArray("notes")?.objects()?.map { o ->
                val id = o.getLong("id")
                require(id > 0) { "Invalid note id" }
                Note(
                    id = id,
                    logId = o.getLong("logId"),
                    createdAt = o.optLong("createdAt", 0L),
                    text = o.getString("text")
                )
            }?.filter { it.logId in logIds }.orEmpty()

            val plans = root.optJSONArray("plans")?.objects()?.map { o ->
                val id = o.getLong("id")
                require(id > 0) { "Invalid plan id" }
                val daysArr = o.optJSONArray("repeatDays")
                val repeatDays = if (daysArr == null) emptyList() else (0 until daysArr.length()).map { daysArr.getInt(it) }.filter { it in 1..7 }.distinct()
                Plan(
                    id = id,
                    eventId = o.getLong("eventId"),
                    plannedAt = o.getLong("plannedAt"),
                    remindOffsetMin = if (!o.has("remindOffsetMin") || o.isNull("remindOffsetMin")) null else o.getInt("remindOffsetMin"),
                    repeatDays = repeatDays,
                    status = PlanStatus.valueOf(o.optString("status", PlanStatus.PENDING.name)),
                    startedLogId = if (!o.has("startedLogId") || o.isNull("startedLogId")) null else o.getLong("startedLogId"),
                    createdAt = o.optLong("createdAt", 0L)
                )
            }?.filter { it.eventId in typeIds }.orEmpty()

            return BackupData(types, logs, notes, plans)
        } catch (e: Exception) {
            throw BackupFormatException("This backup is damaged and can't be restored.")
        }
    }

    /** One row per log, newest last. Times are local ISO-8601. */
    fun toCsv(data: BackupData, zone: ZoneId = ZoneId.systemDefault()): String {
        val types = data.eventTypes.associateBy { it.id }
        val notesByLog = data.notes.groupBy { it.logId }
        val iso = DateTimeFormatter.ISO_OFFSET_DATE_TIME
        fun time(millis: Long) = iso.format(Instant.ofEpochMilli(millis).atZone(zone))
        val out = StringBuilder("event,category,type,start,end,duration_minutes,note\n")
        data.logs.sortedBy { it.startTime }.forEach { l ->
            val t = types[l.eventTypeId]
            val isSession = t?.eventMode == EventMode.DURATION
            val minutes = if (isSession && l.endTime != null && l.endTime >= l.startTime) {
                ((l.endTime - l.startTime) / 60_000).toString()
            } else ""
            val noteText = notesByLog[l.id]?.map { it.text }?.takeIf { it.isNotEmpty() }?.joinToString(" | ")
                ?: l.note.orEmpty()
            out.append(
                listOf(
                    t?.name.orEmpty(),
                    t?.category.orEmpty(),
                    if (isSession) "session" else "moment",
                    time(l.startTime),
                    l.endTime?.takeIf { isSession }?.let(::time).orEmpty(),
                    minutes,
                    noteText,
                ).joinToString(",") { csvField(it) }
            ).append('\n')
        }
        return out.toString()
    }

    private fun csvField(value: String): String =
        if (value.any { it == ',' || it == '"' || it == '\n' || it == '\r' }) {
            "\"" + value.replace("\"", "\"\"") + "\""
        } else {
            value
        }

    private fun JSONArray.objects(): List<JSONObject> = (0 until length()).map { getJSONObject(it) }

    private fun JSONObject.optStringOrNull(key: String): String? =
        if (!has(key) || isNull(key)) null else getString(key)
}
