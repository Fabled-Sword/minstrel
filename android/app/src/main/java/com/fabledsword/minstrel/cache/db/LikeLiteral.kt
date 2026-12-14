package com.fabledsword.minstrel.cache.db

/**
 * Escapes [text] for a LIKE pattern so it matches only itself: `%` and `_`
 * stop being wildcards, and `\` is the escape character. A query using it
 * must say `ESCAPE '\'`, because SQLite's LIKE has no escape character by
 * default.
 */
fun likeLiteral(text: String): String =
    text
        .replace("\\", "\\\\")
        .replace("%", "\\%")
        .replace("_", "\\_")
