package com.myrgic.stage.core

import okhttp3.HttpUrl

/** A way into a Stage's connector: a [StageLink], or a signed-in [StageAccount]. */
abstract class StageAccess internal constructor() {
    internal abstract val endpoint: HttpUrl

    val host: String get() = endpoint.host

    /** The owner's approvals page on the same Stage. Approvals are only ever answered there. */
    val approvalsUrl: String get() = endpoint.newBuilder().encodedPath("/approvals").build().toString()

    /** The token a request carries, or null when the address itself is the credential. */
    internal open suspend fun bearer(): String? = null

    /** Called when the Stage refused [token]. Returns another to try once, or null when there is none. */
    internal open suspend fun replace(token: String): String? = null
}
