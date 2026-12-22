package com.example.loglife.util

/**
 * Returns this icon string when it is a custom unicode emoji (as opposed to an
 * ASCII Material icon name like "work" or "access_alarm"), or null otherwise.
 */
fun String?.customEmojiOrNull(): String? {
    val trimmed = this?.trim().orEmpty()
    if (trimmed.isEmpty()) return null
    return trimmed.takeIf { s -> s.any { it.code >= 128 } }
}

/** Curated quick-pick emojis for event tiles (users can also type any emoji). */
val QuickEventEmojis: List<String> = listOf(
    "☕", "💸", "💰", "🍽️", "🏋️", "💻", "📚", "😴",
    "🚶", "🎮", "🎵", "🧘", "🚿", "🛒", "💊", "✨",
)
