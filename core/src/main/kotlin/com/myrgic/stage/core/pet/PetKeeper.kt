package com.myrgic.stage.core.pet

/**
 * One pet on one device, without a phone or the game. Everything is worked out from
 * the list of acts, so there is nothing to run while nobody looks.
 *
 * @param device this device's own name in the list of acts
 * @param saved what [save] was last given, or null
 * @param clock the time, in minutes since 1970
 */
class PetKeeper(
    private val device: String,
    saved: String?,
    private val clock: () -> Int,
    private val save: (String) -> Unit,
) {
    private var log = saved?.let(PetLog::fromJson) ?: PetLog()

    /** A watch that ran flat can wake up in 1970. Until its clock is set, no time has passed. */
    private fun minute(): Int = clock().takeIf { it >= MADE } ?: maxOf(MADE, log.acts.maxOfOrNull { it.t } ?: 0)

    /** How the pet is right now. [finds] is what it has so far if it is out, [trip] where. */
    data class Look(val pet: Pet, val trip: Trip?, val finds: Finds?)

    fun look(): Look {
        val now = minute()
        log = log.right(now)
        val state = log.at(now)
        return Look(state.pets[ID] ?: Pet.fresh(now), state.trip, state.finds)
    }

    /** False if it is out. */
    fun pat(): Boolean {
        val before = look()
        if (before.trip != null) return false
        val next = log.with(device, minute(), ID, Deed.PAT)
        // One that would change nothing isn't written down, or a fidgety hand would fill the watch.
        val after = next.at(minute()).pets.getValue(ID)
        if (after.joy != before.pet.joy || after.close != before.pet.close) keep(next)
        return true
    }

    /** Where it would go next: every isle in turn. */
    val nextIsle: Isle get() = Isle.entries[log.acts.count { it.deed == Deed.SEND } % Isle.entries.size]

    fun send() {
        if (look().trip == null) keep(log.with(device, minute(), ID, Deed.SEND, nextIsle))
    }

    /** Home it comes, with what it found. Null if it wasn't out. The game pays out what was found, once the two are linked. */
    fun call(): Homecoming? {
        if (look().trip == null) return null
        keep(log.with(device, minute(), ID, Deed.CALL))
        return log.at(minute()).done.last()
    }

    private fun keep(next: PetLog) {
        log = next
        save(next.toJson())
    }

    private companion object {
        /** The pet's name in the list of acts, until the game hands over one of its own. */
        const val ID = "watch-pet"

        /** The start of 2026. This was made later, so an earlier clock is wrong. */
        const val MADE = 29_453_760
    }
}
