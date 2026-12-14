package com.fabledsword.minstrel.cache.db

import org.junit.jupiter.api.Test
import kotlin.test.assertEquals

class LikeLiteralTest {
    @Test
    fun `wildcards and the escape character are escaped with a backslash`() {
        assertEquals("""100\%\_Club \\ Live""", likeLiteral("""100%_Club \ Live"""))
    }

    @Test
    fun `text with nothing to escape is unchanged`() {
        assertEquals("Copper Lanterns", likeLiteral("Copper Lanterns"))
    }
}
