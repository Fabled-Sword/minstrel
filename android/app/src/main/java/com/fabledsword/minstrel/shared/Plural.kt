package com.fabledsword.minstrel.shared

import java.text.NumberFormat

/**
 * A count with its noun: "1 track", "12,345 tracks". The number is formatted
 * for the listener's locale, as the web app's counts are. The app's one way to
 * say a count; PluralTest names any hand-written copy.
 */
fun plural(
    n: Int,
    one: String,
    many: String,
): String = "${NumberFormat.getIntegerInstance().format(n)} ${if (n == 1) one else many}"
