package com.myrgic.stage.ui

import android.text.format.DateUtils
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.unit.dp

@Composable
fun Eyebrow(text: String, modifier: Modifier = Modifier, color: Color = Tokens.fg3) =
    Text(text.uppercase(), modifier, color = color, style = Type.eyebrow)

@Composable
fun Action(label: String, onClick: () -> Unit, modifier: Modifier = Modifier, enabled: Boolean = true, primary: Boolean = false) {
    OutlinedButton(
        onClick, modifier.heightIn(min = 48.dp), enabled,
        shape = RoundedCornerShape(4.dp),
        border = BorderStroke(1.dp, if (primary && enabled) Tokens.accent else Tokens.border),
        colors = ButtonDefaults.outlinedButtonColors(
            containerColor = if (primary) Tokens.bgElevated else Color.Transparent,
            contentColor = Tokens.fg, disabledContentColor = Tokens.fg4,
        ),
        contentPadding = PaddingValues(horizontal = 16.dp, vertical = 12.dp),
    ) { Text(label, style = Type.small, color = if (enabled) Tokens.fg else Tokens.fg4) }
}

/** A quiet action set in the text's own size, with a full-size touch target. */
@Composable
fun Link(label: String, onClick: () -> Unit, modifier: Modifier = Modifier, color: Color = Tokens.accent) =
    TextButton(onClick, modifier.heightIn(min = 48.dp), contentPadding = PaddingValues(horizontal = 12.dp)) {
        Text(label, style = Type.small, color = color)
    }

@Composable
fun Field(
    value: String,
    onChange: (String) -> Unit,
    label: String,
    modifier: Modifier = Modifier,
    singleLine: Boolean = false,
    transformation: VisualTransformation = VisualTransformation.None,
    keyboard: KeyboardOptions = KeyboardOptions.Default,
    actions: KeyboardActions = KeyboardActions.Default,
) {
    var focused by remember { mutableStateOf(false) }
    BasicTextField(
        value, onChange,
        modifier.fillMaxWidth().onFocusChanged { focused = it.isFocused }.semantics { contentDescription = label },
        textStyle = Type.body.copy(color = Tokens.fg), singleLine = singleLine, maxLines = if (singleLine) 1 else 6,
        cursorBrush = SolidColor(Tokens.accent), visualTransformation = transformation,
        keyboardOptions = keyboard, keyboardActions = actions,
        decorationBox = { inner ->
            Box(
                Modifier.border(1.dp, if (focused) Tokens.accent else Tokens.borderLight, RoundedCornerShape(4.dp))
                    .heightIn(min = 48.dp).padding(horizontal = 14.dp, vertical = 12.dp),
                Alignment.CenterStart,
            ) {
                if (value.isEmpty()) Text(label, style = Type.body, color = Tokens.fg3)
                inner()
            }
        },
    )
}

/** Something went wrong: a left rule, the words, and what can be done about it. */
@Composable
fun Notice(text: String, modifier: Modifier = Modifier, action: String? = null, onAction: () -> Unit = {}) {
    Row(
        modifier.fillMaxWidth().background(Tokens.bgCard).border(1.dp, Tokens.border).padding(start = 16.dp, end = 4.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(text, Modifier.weight(1f).padding(vertical = 12.dp), style = Type.small, color = Tokens.fg2)
        if (action != null) Link(action, onAction)
    }
}

@Composable
fun Empty(title: String, detail: String, modifier: Modifier = Modifier) = Column(modifier.padding(24.dp)) {
    Text(title, style = Type.h3)
    Text(detail, Modifier.padding(top = 8.dp), style = Type.small)
}

fun ago(seconds: Long?, now: Long = System.currentTimeMillis()): String {
    val at = (seconds ?: return "") * 1000
    if (now - at < DateUtils.MINUTE_IN_MILLIS) return "now"
    return DateUtils.getRelativeTimeSpanString(at, now, DateUtils.MINUTE_IN_MILLIS, DateUtils.FORMAT_ABBREV_ALL).toString()
}
