package com.example.calendar.data

/**
 * Android-safe Russian word helpers.
 *
 * Desktop Java accepts `(?iU)\\b`, but Android's `Pattern` rejects `U` /
 * `UNICODE_CHARACTER_CLASS` and treats `\\b`/`\\w` as ASCII-only. Use explicit
 * Unicode letter/digit classes instead.
 */
internal object RuRegex {
    const val W = """[\p{L}\p{N}_]"""

    fun word(body: String): Regex =
        // (?iu) = case-insensitive + UNICODE_CASE for Cyrillic; do not use (?U) (broken on Android).
        Regex("""(?iu)(?<!$W)(?:$body)(?!$W)""")

    fun containsWord(text: String, body: String): Boolean =
        word(body).containsMatchIn(text)
}
