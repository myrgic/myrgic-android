package com.myrgic.stage

import kotlinx.coroutines.flow.StateFlow

/** Where an update stands. [found] is the number of a newer version, once one is known. */
data class UpdateState(val installed: String, val found: String? = null, val step: Step = Step.Rest, val note: String? = null) {
    sealed interface Step {
        data object Rest : Step
        data object Checking : Step
        data class Downloading(val part: Float) : Step

        /** Handed to Android, which replaces the app. */
        data object Installing : Step
    }
}

/**
 * How the app finds and installs newer versions of itself. Each product
 * flavor brings its own `updates(context)`, which is null where the store
 * that installed the app also updates it.
 */
interface Updates {
    val state: StateFlow<UpdateState>

    /** Looks at most once a day, and stays quiet about failures. */
    suspend fun checkDaily()

    /** Looks now, because the person asked. */
    suspend fun check()

    /** Installs the version in [UpdateState.found]. */
    suspend fun install()
}
