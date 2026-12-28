package com.myrgic.stage.core.pet

import com.myrgic.stage.core.long
import com.myrgic.stage.core.objects
import com.myrgic.stage.core.string
import kotlinx.serialization.SerializationException
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.addJsonObject
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import kotlinx.serialization.json.putJsonArray

// The pet rules of Myrgic Isles, the same as pet.js in the game: every device that
// has the same acts works out the same pet. Whole numbers only, no clock and no dice.
// PetLogTest holds this to answers the game's own pet.js gave. A device that only
// looks after a pet needs no more than this. Joining the lists of two devices and
// settling old acts are still only in pet.js.

/** What somebody can do. The three that have [Does] are care; the other two are about trips. */
enum class Deed(val word: String, internal val does: Does? = null) {
    PAT("pat", Does(joy = 12, food = 0, close = 1, wait = 20)),
    FEED("feed", Does(joy = 4, food = 60, close = 2, wait = 180)),
    PLAY("play", Does(joy = 45, food = -8, close = 3, wait = 120)),
    SEND("send"),
    CALL("call"),
}

/** [wait]: for so many minutes the same deed brings nobody any closer. */
internal class Does(val joy: Int, val food: Int, val close: Int, val wait: Int)

/** Where a pet can go, and out of a hundred finds how many are what. */
enum class Isle(val word: String, internal val shells: Int, internal val learn: Int, internal val gift: Int) {
    HEARTH("hearth", 35, 15, 1),
    PALM("palm", 60, 10, 1),
    PINE("pine", 20, 50, 1),
    EMBER("ember", 15, 60, 1),
    LANTERN("lantern", 35, 25, 3),
    LOOSE("loose", 30, 30, 2),
}

/** One thing somebody did. [t]: minutes since 1970. [d] and [n]: which device, and its how many-th act; together they name the act. */
data class Act(val t: Int, val d: String, val n: Int, val id: String, val deed: Deed, val to: Isle? = null)

data class Pet(val food: Int, val joy: Int, val at: Int, val close: Int, val last: Map<Deed, Int>) {
    /** How close you are, from none to five. */
    val hearts: Int get() = HEARTS.count { close >= it }

    companion object {
        const val FULL = 100

        /** Nothing falls below this for being left alone. */
        const val LOW = 25

        val HEARTS = listOf(6, 20, 45, 80, 130)

        fun fresh(t: Int) = Pet(food = 70, joy = 60, at = t, close = 0, last = emptyMap())
    }
}

/** What a trip has brought. [n]: how many finds it had time for. [full]: it can carry no more. */
data class Finds(val n: Int, val full: Boolean, val shells: Int, val learn: Int, val gift: Int)

data class Trip(val key: String, val id: String, val to: Isle, val t: Int, val hearts: Int)

data class Homecoming(val trip: Trip, val at: Int, val finds: Finds)

data class PetState(val pets: Map<String, Pet>, val trip: Trip?, val finds: Finds?, val done: List<Homecoming>)

/** Everything that was done. How the pets are follows from it. */
class PetLog(val acts: List<Act> = emptyList()) {

    fun at(t: Int): PetState {
        val pets = linkedMapOf<String, Pet>()
        val done = mutableListOf<Homecoming>()
        var trip: Trip? = null
        for (act in acts.filter { it.t <= t }.sortedWith(ORDER)) {
            var pet = (pets[act.id] ?: Pet.fresh(act.t)).since(act.t)
            val away = trip?.takeIf { it.id == act.id }
            val does = act.deed.does
            when {
                does != null -> if (away == null) pet = pet.after(act, does)
                act.deed == Deed.SEND -> if (trip == null && act.to != null) {
                    trip = Trip("${act.d}/${act.n}", act.id, act.to, act.t, pet.hearts)
                }
                away != null -> {
                    val finds = finds(away, act.t)
                    done += Homecoming(away, act.t, finds)
                    pet = pet.copy(close = pet.close + minOf(4, finds.n / 9))
                    trip = null
                }
            }
            pets[act.id] = pet
        }
        return PetState(pets.mapValues { it.value.since(t) }, trip, trip?.let { finds(it, t) }, done)
    }

    /** With one more act, never earlier than the ones that are there. */
    fun with(d: String, t: Int, id: String, deed: Deed, to: Isle? = null): PetLog {
        val act = Act(
            t = maxOf(t, 1, acts.maxOfOrNull { it.t } ?: 0),
            d = d,
            n = acts.filter { it.d == d }.maxOfOrNull { it.n + 1 } ?: 0,
            id = id,
            deed = deed,
            to = to,
        )
        require(act.sound()) { "not an act: $act" }
        return PetLog(acts + act)
    }

    /**
     * The clock was ahead and has been put right: the last act was now, and the others as long
     * before it as they were. (The game moves only those still to come, but it settles old acts first.
     * Here that would put them all in one minute, and most of the closeness would be gone.)
     */
    fun right(t: Int): PetLog {
        val ahead = (acts.maxOfOrNull { it.t } ?: 0) - t
        return if (ahead <= 0) this else PetLog(acts.map { it.copy(t = maxOf(1, it.t - ahead)) })
    }

    fun toJson(): String = buildJsonObject {
        putJsonArray("acts") {
            for (act in acts) addJsonObject {
                put("t", act.t)
                put("d", act.d)
                put("n", act.n)
                put("id", act.id)
                put("a", act.deed.word)
                act.to?.let { put("w", it.word) }
            }
        }
    }.toString()

    companion object {
        private const val FOOD_LASTS = 9
        private const val JOY_LASTS = 12
        private const val FIND_EVERY = 20
        private const val MOST_FINDS = 36
        private val NAME = Regex("[A-Za-z0-9_-]{1,24}")

        private val ORDER = compareBy<Act>({ it.t }, { it.d }, { it.n })

        /** Reads what [toJson] wrote. What isn't an act is left out, so a damaged file never stops the app. */
        fun fromJson(text: String): PetLog {
            val saved = try {
                Json.parseToJsonElement(text) as? JsonObject
            } catch (_: SerializationException) {
                null
            }
            return PetLog(saved?.objects("acts").orEmpty().mapNotNull { it.toAct() })
        }

        private const val MOST_ACTS = 1_000_000_000

        private fun JsonObject.toAct(): Act? {
            val word = string("a")
            val isle = string("w")
            return Act(
                t = whole("t") ?: return null,
                d = string("d") ?: return null,
                n = whole("n")?.takeIf { it < MOST_ACTS } ?: return null,
                id = string("id") ?: return null,
                deed = Deed.entries.find { it.word == word } ?: return null,
                to = Isle.entries.find { it.word == isle },
            ).takeIf { it.sound() }
        }

        private fun JsonObject.whole(name: String): Int? = long(name)?.takeIf { it in 0..Int.MAX_VALUE }?.toInt()

        private fun Act.sound() = t in 1 until 100_000_000 && n >= 0 && NAME.matches(d) && NAME.matches(id) &&
            (deed != Deed.SEND || to != null)

        private fun Pet.since(t: Int): Pet {
            val gone = maxOf(0, t - at)
            fun left(had: Int, lasts: Int) = maxOf(minOf(had, Pet.LOW), had - gone / lasts)
            return copy(food = left(food, FOOD_LASTS), joy = left(joy, JOY_LASTS), at = maxOf(at, t))
        }

        private fun Pet.after(act: Act, does: Does): Pet {
            fun more(had: Int, by: Int) = if (by == 0) had else (had + by).coerceIn(Pet.LOW, Pet.FULL)
            val closer = last[act.deed].let { it == null || act.t - it >= does.wait }
            return copy(
                food = more(food, does.food),
                joy = more(joy, does.joy),
                close = if (closer) close + does.close else close,
                last = if (closer) last + (act.deed to act.t) else last,
            )
        }

        private fun finds(trip: Trip, t: Int): Finds {
            val n = ((t - trip.t) / FIND_EVERY).coerceIn(0, MOST_FINDS)
            var shells = 0
            var learn = 0
            var gift = 0
            for (i in 0 until n) {
                val h = hash("${trip.id}|${trip.t}|${trip.to.word}|$i")
                val r = (h % 100u).toInt()
                val more = h shr 8
                when {
                    r < trip.to.gift -> gift = 1
                    r < trip.to.gift + trip.to.shells -> shells += if (more % 3u == 0u) 2 else 1
                    r < trip.to.gift + trip.to.shells + trip.to.learn -> learn += 4 + (more % 5u).toInt()
                }
            }
            return Finds(n, n >= MOST_FINDS, shells + shells * trip.hearts / 10, learn, gift)
        }

        /** Thirty-two bits out of some words, the same on every device. */
        private fun hash(text: String): UInt {
            var h = 0x811c9dc5u
            for (c in text) h = (h xor c.code.toUInt()) * 0x01000193u
            h = (h xor (h shr 15)) * 0x2c1b3c6du
            h = (h xor (h shr 12)) * 0x297a2d39u
            return h xor (h shr 15)
        }
    }
}
