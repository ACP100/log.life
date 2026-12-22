package com.example.loglife.util

import com.example.loglife.data.model.EventMode
import com.example.loglife.data.model.EventType
import com.example.loglife.data.repository.EventTypeRepository

/**
 * Provides default event types (with emojis) for initial app setup, plus
 * a safe one-time backfill that upgrades legacy ASCII icon names to emojis.
 */
object DefaultEventTypes {

    private const val EMOJI_WAKE_UP = "🌅"
    private const val EMOJI_SLEEP = "😴"
    private const val EMOJI_EAT = "🍽️"
    private const val EMOJI_SNACK = "🍪"
    private const val EMOJI_SHOWER = "🚿"
    private const val EMOJI_NAP = "💤"
    private const val EMOJI_WORK = "💼"
    private const val EMOJI_STUDY = "📖"
    private const val EMOJI_CODING = "💻"
    private const val EMOJI_READING = "📚"
    private const val EMOJI_GYM = "🏋️"
    private const val EMOJI_EXERCISE = "🏃"
    private const val EMOJI_CYCLING = "🚴"
    private const val EMOJI_WALKING = "🚶"
    private const val EMOJI_RUNNING = "🏃‍♂️"
    private const val EMOJI_GO_OUTSIDE = "🌳"
    private const val EMOJI_SOCIAL = "👥"
    private const val EMOJI_GAMING = "🎮"
    private const val EMOJI_WATCHING_TV = "📺"
    private const val EMOJI_WATCHING_MOVIE = "🎬"
    private const val EMOJI_MUSIC = "🎵"
    private const val EMOJI_RELAXING = "🧘"

    private val defaultEmojiByName: Map<String, String> = mapOf(
        "wake up" to EMOJI_WAKE_UP,
        "sleep" to EMOJI_SLEEP,
        "eat" to EMOJI_EAT,
        "snack" to EMOJI_SNACK,
        "shower" to EMOJI_SHOWER,
        "nap" to EMOJI_NAP,
        "work" to EMOJI_WORK,
        "study" to EMOJI_STUDY,
        "coding" to EMOJI_CODING,
        "reading" to EMOJI_READING,
        "gym" to EMOJI_GYM,
        "exercise" to EMOJI_EXERCISE,
        "cycling" to EMOJI_CYCLING,
        "walking" to EMOJI_WALKING,
        "walk" to EMOJI_WALKING,
        "running" to EMOJI_RUNNING,
        "run" to EMOJI_RUNNING,
        "go outside" to EMOJI_GO_OUTSIDE,
        "social" to EMOJI_SOCIAL,
        "gaming" to EMOJI_GAMING,
        "watching tv" to EMOJI_WATCHING_TV,
        "watching movie" to EMOJI_WATCHING_MOVIE,
        "music" to EMOJI_MUSIC,
        "relaxing" to EMOJI_RELAXING,
        // Common user-created activities
        "coffee" to "☕",
        "tea" to "🍵",
        "deep work" to "🎯",
        "lunch" to "🍛",
        "dinner" to "🍜",
        "breakfast" to "🥐",
        "water" to "💧",
        "meds" to "💊",
        "medicine" to "💊",
        "meditation" to "🧘",
        "yoga" to "🧘",
        "commute" to "🚌",
        "drive" to "🚗",
        "shopping" to "🛒",
        "groceries" to "🛒",
        "call" to "📞",
        "meeting" to "🗓️",
        "laundry" to "🧺",
        "cleaning" to "🧹",
        "money in" to "📈",
        "money out" to "📉",
    )

    fun suggestedEmojiFor(name: String): String? =
        defaultEmojiByName[name.trim().lowercase()]

    /**
     * Upgrades existing activities that still have legacy ASCII icon names
     * (like "work", "access_alarm", "event") to their matching emoji.
     * Leaves blank icons ("") untouched so users who explicitly chose "Use colour dot" keep it.
     */
    suspend fun backfillMissingEmojis(repo: EventTypeRepository): Boolean {
        var changed = false
        val now = System.currentTimeMillis()
        repo.getAllEventTypes().forEach { type ->
            if (type.icon.isNotBlank() && type.icon.customEmojiOrNull() == null) {
                val emoji = suggestedEmojiFor(type.name)
                if (emoji != null) {
                    repo.updateEventType(type.copy(icon = emoji, updatedAt = now))
                    changed = true
                }
            }
        }
        return changed
    }

    /**
     * Returns a list of default event types to be inserted on first app launch.
     */
    fun getDefaultEventTypes(): List<EventType> {
        return listOf(
            // Everyday
            EventType(
                name = "Wake Up",
                icon = EMOJI_WAKE_UP,
                eventMode = EventMode.INSTANT,
                category = "Daily Routine"
            ),
            EventType(
                name = "Sleep",
                icon = EMOJI_SLEEP,
                eventMode = EventMode.DURATION,
                category = "Daily Routine"
            ),
            EventType(
                name = "Eat",
                icon = EMOJI_EAT,
                eventMode = EventMode.DURATION,
                category = "Daily Routine"
            ),
            EventType(
                name = "Snack",
                icon = EMOJI_SNACK,
                eventMode = EventMode.DURATION,
                category = "Daily Routine"
            ),
            EventType(
                name = "Shower",
                icon = EMOJI_SHOWER,
                eventMode = EventMode.DURATION,
                category = "Daily Routine"
            ),
            EventType(
                name = "Nap",
                icon = EMOJI_NAP,
                eventMode = EventMode.DURATION,
                category = "Daily Routine"
            ),

            // Work / Learning
            EventType(
                name = "Work",
                icon = EMOJI_WORK,
                eventMode = EventMode.DURATION,
                category = "Work"
            ),
            EventType(
                name = "Study",
                icon = EMOJI_STUDY,
                eventMode = EventMode.DURATION,
                category = "Learning"
            ),
            EventType(
                name = "Coding",
                icon = EMOJI_CODING,
                eventMode = EventMode.DURATION,
                category = "Work"
            ),
            EventType(
                name = "Reading",
                icon = EMOJI_READING,
                eventMode = EventMode.DURATION,
                category = "Learning"
            ),

            // Activity
            EventType(
                name = "Gym",
                icon = EMOJI_GYM,
                eventMode = EventMode.DURATION,
                category = "Health"
            ),
            EventType(
                name = "Exercise",
                icon = EMOJI_EXERCISE,
                eventMode = EventMode.DURATION,
                category = "Health"
            ),
            EventType(
                name = "Cycling",
                icon = EMOJI_CYCLING,
                eventMode = EventMode.DURATION,
                category = "Health"
            ),
            EventType(
                name = "Walking",
                icon = EMOJI_WALKING,
                eventMode = EventMode.DURATION,
                category = "Health"
            ),
            EventType(
                name = "Running",
                icon = EMOJI_RUNNING,
                eventMode = EventMode.DURATION,
                category = "Health"
            ),
            EventType(
                name = "Go Outside",
                icon = EMOJI_GO_OUTSIDE,
                eventMode = EventMode.DURATION,
                category = "Health"
            ),

            // Social / Leisure
            EventType(
                name = "Social",
                icon = EMOJI_SOCIAL,
                eventMode = EventMode.DURATION,
                category = "Leisure"
            ),
            EventType(
                name = "Gaming",
                icon = EMOJI_GAMING,
                eventMode = EventMode.DURATION,
                category = "Leisure"
            ),
            EventType(
                name = "Watching TV",
                icon = EMOJI_WATCHING_TV,
                eventMode = EventMode.DURATION,
                category = "Leisure"
            ),
            EventType(
                name = "Watching Movie",
                icon = EMOJI_WATCHING_MOVIE,
                eventMode = EventMode.DURATION,
                category = "Leisure"
            ),
            EventType(
                name = "Music",
                icon = EMOJI_MUSIC,
                eventMode = EventMode.DURATION,
                category = "Leisure"
            ),
            EventType(
                name = "Relaxing",
                icon = EMOJI_RELAXING,
                eventMode = EventMode.DURATION,
                category = "Leisure"
            )
        )
    }
}