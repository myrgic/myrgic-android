package com.myrgic.stage.tasker

import android.content.Intent
import android.os.Bundle
import com.myrgic.stage.core.Bridge
import com.myrgic.stage.core.Grant

/**
 * The part of the Locale/Tasker plugin protocol that the bridge needs. Written
 * here rather than taken from Tasker's plugin library, which is under the GPL.
 */
internal object Protocol {
    const val EDIT = "com.twofortyfouram.locale.intent.action.EDIT_SETTING"
    const val FIRE = "com.twofortyfouram.locale.intent.action.FIRE_SETTING"
    const val BUNDLE = "com.twofortyfouram.locale.intent.extra.BUNDLE"
    const val BLURB = "com.twofortyfouram.locale.intent.extra.BLURB"
    private const val TASKER = "net.dinglisch.android.tasker"
    const val VARIABLES = "$TASKER.extras.VARIABLES"
    private const val REPLACE_KEYS = "$TASKER.extras.VARIABLE_REPLACE_KEYS"
    private const val TIMEOUT = "$TASKER.extras.REQUESTED_TIMEOUT"
    private const val RELEVANT = "$TASKER.RELEVANT_VARIABLES"

    const val OK = -1 // Activity.RESULT_OK
    const val FAILED = 2

    const val TOKEN = "token"
    const val TEXT = "text"

    /** What the setup screen hands back. The automation app stores it and sends the bundle with each run. */
    fun setUp(grant: Grant, text: String?): Intent {
        val bundle = Bundle().apply {
            putString(TOKEN, grant.token)
            if (text != null) {
                putString(TEXT, text)
                putString(REPLACE_KEYS, TEXT)
            }
        }
        val post = grant.kind == Grant.Kind.POST
        return Intent().putExtra(BUNDLE, bundle)
            .putExtra(BLURB, if (post) "${grant.roomTitle}: $text" else grant.roomTitle)
            .putExtra(TIMEOUT, 15_000)
            .putExtra(
                RELEVANT,
                if (post) arrayOf("%stage_id\nLine id\n") else arrayOf(
                    "%stage_count\nHow many new lines\n", "%stage_text()\nText of each new line\n",
                    "%stage_from()\nWho wrote each line\n", "%stage_more\ntrue when more lines wait\n",
                ),
            )
    }

    /** The result code and the variables an [answer] becomes. */
    fun result(answer: Bridge.Answer): Pair<Int, Bundle> {
        val vars = Bundle()
        when (answer) {
            is Bridge.Answer.No -> vars.putString("%errmsg", answer.reason)
            is Bridge.Answer.Posted -> vars.putString("%stage_id", answer.messageId)
            is Bridge.Answer.Lines -> {
                vars.putString("%stage_count", answer.lines.size.toString())
                vars.putString("%stage_more", answer.more.toString())
                answer.lines.forEachIndexed { i, line ->
                    vars.putString("%stage_text${i + 1}", line.text)
                    vars.putString("%stage_from${i + 1}", line.speaker)
                }
            }
        }
        return (if (answer is Bridge.Answer.No) FAILED else OK) to Bundle().apply { putBundle(VARIABLES, vars) }
    }
}
