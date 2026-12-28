package com.myrgic.stage.core.pet

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class PetKeeperTest {
    private var now = 29_900_000
    private var file: String? = null
    private fun keeper() = PetKeeper("watch-1", file, { now }) { file = it }

    @Test
    fun `a pat cheers it up and brings you closer`() {
        val keeper = keeper()
        assertEquals(60, keeper.look().pet.joy)
        assertTrue(keeper.pat())
        assertEquals(72, keeper.look().pet.joy)
        repeat(5) { now += 20; keeper.pat() }
        assertEquals(1, keeper.look().pet.hearts)
    }

    @Test
    fun `nothing is lost when the app is closed`() {
        val first = keeper().apply { pat(); send() }
        now += 100
        assertEquals(first.look(), keeper().look())
    }

    @Test
    fun `pats that change nothing are not kept`() {
        val keeper = keeper()
        repeat(500) { keeper.pat() }
        assertTrue(PetLog.fromJson(checkNotNull(file)).acts.size < 10)
    }

    @Test
    fun `it goes out, finds things and comes home`() {
        val keeper = keeper()
        assertNull(keeper.call())
        assertEquals(Isle.HEARTH, keeper.nextIsle)
        keeper.send()
        assertFalse(keeper.pat())
        now += 24 * 60
        val out = keeper.look()
        assertEquals(Isle.HEARTH, out.trip?.to)
        assertTrue(checkNotNull(out.finds).full)
        val home = checkNotNull(keeper.call())
        assertEquals(out.finds, home.finds)
        assertNull(keeper.look().trip)
        assertEquals(Isle.PALM, keeper.nextIsle)
    }

    @Test
    fun `left alone for a year it is only a little bored`() {
        val keeper = keeper().apply { pat() }
        now += 365 * 24 * 60
        assertEquals(Pet.LOW, keeper.look().pet.joy)
        assertNotNull(keeper().look())
    }

    @Test
    fun `a clock put back does not freeze it`() {
        keeper().pat()
        now -= 10_000
        val keeper = keeper()
        assertEquals(72, keeper.look().pet.joy)
        now += 20
        keeper.pat()
        assertEquals(83, keeper.look().pet.joy)
    }

    @Test
    fun `a clock put back takes no closeness away`() {
        val keeper = keeper()
        repeat(140) { keeper.pat(); now += 20 }
        val close = keeper.look().pet.close
        assertEquals(140, close)
        now -= 60_000
        assertEquals(close, keeper().look().pet.close)
        keeper().pat()
        now += 60_000
        assertTrue(keeper().look().pet.close >= close)
    }

    @Test
    fun `a watch that has forgotten the time stands still until it knows it`() {
        keeper().apply { pat(); send() }
        val out = keeper().look()
        val then = now
        now = 3
        assertEquals(out, keeper().look())
        now = then + 200
        assertEquals(10, keeper().look().finds?.n)
    }
}
