package com.myrgic.stage.core.pet

import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonObjectBuilder
import kotlinx.serialization.json.addJsonObject
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.int
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.put
import kotlinx.serialization.json.putJsonArray
import kotlinx.serialization.json.putJsonObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class PetLogTest {
    /** Each case is {acts, at, is}: a list of acts, a minute, and what pet.js answers for it. */
    private val golden: JsonArray =
        Json.parseToJsonElement(checkNotNull(javaClass.getResource("/pet-golden.json")).readText()).jsonArray

    @Test
    fun `works out what the game works out`() {
        assertTrue(golden.size >= 6)
        golden.map { it.jsonObject }.forEachIndexed { i, case ->
            val log = PetLog.fromJson(buildJsonObject { put("acts", case.getValue("acts")) }.toString())
            assertEquals("case $i reads every act", case.getValue("acts").jsonArray.size, log.acts.size)
            assertEquals("case $i", case.getValue("is"), log.at(case.getValue("at").jsonPrimitive.int).toJson())
        }
    }

    @Test
    fun `the order acts are kept in does not matter`() {
        val case = golden.first().jsonObject
        val at = case.getValue("at").jsonPrimitive.int
        val log = PetLog.fromJson(buildJsonObject { put("acts", case.getValue("acts")) }.toString())
        assertEquals(log.at(at), PetLog(log.acts.reversed()).at(at))
    }

    @Test
    fun `a file keeps every act`() {
        val log = PetLog().with("watch", 100, "p", Deed.PAT).with("watch", 130, "p", Deed.SEND, Isle.PINE)
        assertEquals(log.acts, PetLog.fromJson(log.toJson()).acts)
    }

    @Test
    fun `what isn't an act is left out`() {
        assertEquals(emptyList<Act>(), PetLog.fromJson("not json").acts)
        assertEquals(emptyList<Act>(), PetLog.fromJson("[]").acts)
        val good = """{"t":5,"d":"w","n":0,"id":"p","a":"pat"}"""
        val bad = listOf(
            "7", "null", "{}", good.replace("5", "0"), good.replace("5", "100000000"), good.replace("5", "1.5"),
            good.replace("\"w\"", "\"a b\""), good.replace("pat", "kick"), good.replace("pat", "send"),
            good.replace("\"n\":0", "\"n\":-1"), good.replace("\"n\":0", "\"n\":4294967296"),
        )
        assertEquals(
            listOf(Act(5, "w", 0, "p", Deed.PAT)),
            PetLog.fromJson("""{"acts":[${(bad + good).joinToString()}]}""").acts,
        )
    }

    @Test
    fun `a clock put right does not hold anything up`() {
        val ahead = PetLog().with("w", 9_000, "p", Deed.PAT)
        assertEquals(60, ahead.at(5_000).pets["p"]?.joy ?: 60)
        assertEquals(72, ahead.right(5_000).at(5_000).pets.getValue("p").joy)
        // And without it, the next act still comes after the last.
        assertEquals(9_000, ahead.with("w", 5_000, "p", Deed.PAT).acts.last().t)
    }

    private fun PetState.toJson() = buildJsonObject {
        putJsonObject("pets") {
            for ((id, pet) in pets) putJsonObject(id) {
                put("food", pet.food)
                put("joy", pet.joy)
                put("at", pet.at)
                put("close", pet.close)
                putJsonObject("last") { for ((deed, t) in pet.last) put(deed.word, t) }
                put("hearts", pet.hearts)
            }
        }
        put("trip", trip?.let {
            buildJsonObject {
                trip(it)
                put("hearts", it.hearts)
                putJsonObject("finds") { finds(checkNotNull(finds)) }
            }
        } ?: JsonNull)
        putJsonArray("done") {
            for (home in done) addJsonObject {
                trip(home.trip)
                put("to", home.at)
                finds(home.finds)
            }
        }
        // Only a list with settled acts has counts here, and nothing in the app settles.
        put("count", JsonObject(emptyMap()))
    }

    private fun JsonObjectBuilder.trip(trip: Trip) {
        put("key", trip.key)
        put("id", trip.id)
        put("w", trip.to.word)
        put("t", trip.t)
    }

    private fun JsonObjectBuilder.finds(finds: Finds) {
        put("n", finds.n)
        put("full", finds.full)
        put("shells", finds.shells)
        put("learn", finds.learn)
        put("gift", finds.gift)
    }
}
