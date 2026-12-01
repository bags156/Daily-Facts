package io.github.bags156.dailyfacts.ui

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.text.KeyboardActionScope
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.RectangleShape
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

/** A horizontal rule from the label: 1dp between rows, 5dp between sections, 10dp under the title. */
@Composable
fun Rule(thick: Dp = 1.dp, color: Color = LocalInk.current.ink) {
    Box(Modifier.fillMaxWidth().height(thick).background(color))
}

fun boldThen(bold: String, rest: String): AnnotatedString = buildAnnotatedString {
    withStyle(SpanStyle(fontWeight = FontWeight.Black)) { append(bold) }
    append(rest)
}

/** One line of the label: text on the left, the number on the right. */
@Composable
fun LabelRow(left: AnnotatedString, right: String, rightBold: Boolean = false, indent: Boolean = false, topRule: Boolean = true) {
    Column {
        if (topRule) Rule()
        Row(
            Modifier.fillMaxWidth().padding(start = if (indent) 18.dp else 0.dp, top = 4.dp, bottom = 4.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(left, Modifier.weight(1f), fontSize = 16.sp)
            Text(
                right,
                fontSize = 16.sp,
                fontWeight = if (rightBold) FontWeight.Black else FontWeight.Bold,
                maxLines = 1,
                modifier = Modifier.padding(start = 12.dp),
            )
        }
    }
}

/** A section: heavy rule, bold title, content. */
@Composable
fun Panel(title: String, modifier: Modifier = Modifier, content: @Composable ColumnScope.() -> Unit) {
    Column(modifier.fillMaxWidth().padding(top = 24.dp)) {
        Rule(5.dp)
        Text(
            title,
            fontSize = 24.sp,
            fontWeight = FontWeight.Black,
            lineHeight = 28.sp,
            modifier = Modifier.padding(top = 10.dp, bottom = 12.dp),
        )
        content()
    }
}

@Composable
fun ScreenTitle(text: String) {
    Text(text, fontSize = 40.sp, fontWeight = FontWeight.Black, lineHeight = 44.sp, letterSpacing = (-0.5).sp)
}

@Composable
fun Fine(text: String, modifier: Modifier = Modifier, color: Color = LocalInk.current.mute) {
    Text(text, modifier, fontSize = 13.sp, lineHeight = 18.sp, color = color)
}

@Composable
fun InkButton(
    text: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    ghost: Boolean = false,
    enabled: Boolean = true,
) {
    val c = LocalInk.current
    val pad = PaddingValues(horizontal = 16.dp)
    if (ghost) {
        OutlinedButton(
            onClick = onClick,
            modifier = modifier.heightIn(min = 48.dp),
            enabled = enabled,
            shape = RectangleShape,
            border = BorderStroke(1.5.dp, if (enabled) c.ink else c.edge),
            colors = ButtonDefaults.outlinedButtonColors(contentColor = c.ink),
            contentPadding = pad,
        ) { Text(text, fontWeight = FontWeight.Bold, maxLines = 1) }
    } else {
        Button(
            onClick = onClick,
            modifier = modifier.heightIn(min = 48.dp),
            enabled = enabled,
            shape = RectangleShape,
            colors = ButtonDefaults.buttonColors(containerColor = c.ink, contentColor = c.bg),
            contentPadding = pad,
        ) { Text(text, fontWeight = FontWeight.Bold, maxLines = 1) }
    }
}

/** A small square button for ‹ › steppers. */
@Composable
fun StepButton(symbol: String, description: String, enabled: Boolean = true, onClick: () -> Unit) {
    val c = LocalInk.current
    Box(
        Modifier
            .size(48.dp)
            .border(1.5.dp, if (enabled) c.ink else c.edge)
            .clickable(enabled = enabled, onClickLabel = description, role = Role.Button, onClick = onClick),
        contentAlignment = Alignment.Center,
    ) {
        Text(symbol, fontSize = 24.sp, color = if (enabled) c.ink else c.edge)
    }
}

@Composable
fun Field(
    value: String,
    onValue: (String) -> Unit,
    label: String,
    modifier: Modifier = Modifier,
    number: Boolean = false,
    decimal: Boolean = false,
    placeholder: String? = null,
    secret: Boolean = false,
    singleLine: Boolean = true,
    minLines: Int = 1,
    imeAction: ImeAction = ImeAction.Done,
    onDone: (() -> Unit)? = null,
) {
    // The keyboard's action key (Done, Search, Go or Send, per imeAction) runs onDone and closes the keyboard.
    val keyboard = LocalSoftwareKeyboardController.current
    val action: (KeyboardActionScope.() -> Unit)? = if (onDone == null) {
        null
    } else {
        {
            keyboard?.hide()
            onDone()
        }
    }
    OutlinedTextField(
        value = value,
        onValueChange = onValue,
        modifier = modifier,
        label = { Text(label, maxLines = 1, overflow = TextOverflow.Ellipsis) },
        placeholder = if (placeholder != null) {
            { Text(placeholder, maxLines = 1, overflow = TextOverflow.Ellipsis) }
        } else {
            null
        },
        singleLine = singleLine,
        minLines = minLines,
        shape = RectangleShape,
        visualTransformation = if (secret) PasswordVisualTransformation() else VisualTransformation.None,
        keyboardOptions = KeyboardOptions(
            keyboardType = when {
                secret -> KeyboardType.Password
                decimal -> KeyboardType.Decimal
                number -> KeyboardType.Number
                else -> KeyboardType.Text
            },
            imeAction = imeAction,
        ),
        keyboardActions = KeyboardActions(onDone = action, onSearch = action, onGo = action, onSend = action),
    )
}

/** A row of mutually exclusive choices drawn as one bordered strip. */
@Composable
fun Choices(labels: List<String>, selected: Int, onSelect: (Int) -> Unit, modifier: Modifier = Modifier) {
    val c = LocalInk.current
    Row(modifier.fillMaxWidth().border(1.5.dp, c.ink)) {
        labels.forEachIndexed { i, label ->
            val on = i == selected
            if (i > 0) Box(Modifier.width(1.5.dp).height(48.dp).background(c.ink))
            Box(
                Modifier
                    .weight(1f)
                    .height(48.dp)
                    .background(if (on) c.ink else c.bg)
                    .selectable(selected = on, role = Role.RadioButton, onClick = { onSelect(i) }),
                contentAlignment = Alignment.Center,
            ) {
                Text(
                    label,
                    color = if (on) c.bg else c.ink,
                    fontWeight = FontWeight.Bold,
                    fontSize = 14.sp,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    textAlign = TextAlign.Center,
                    modifier = Modifier.padding(horizontal = 4.dp),
                )
            }
        }
    }
}

/** A logged item: name, value, optional detail, and a remove button. */
@Composable
fun ItemRow(name: AnnotatedString, value: String, detail: String?, removeLabel: String, onRemove: () -> Unit) {
    val c = LocalInk.current
    Column {
        Rule(1.dp, c.edge)
        Row(Modifier.fillMaxWidth().heightIn(min = 48.dp), verticalAlignment = Alignment.CenterVertically) {
            Text(name, Modifier.weight(1f).padding(vertical = 6.dp), fontSize = 16.sp)
            Text(value, fontWeight = FontWeight.Bold, maxLines = 1, modifier = Modifier.padding(start = 10.dp))
            if (detail != null) {
                Text(detail, color = c.mute, maxLines = 1, textAlign = TextAlign.End, modifier = Modifier.width(56.dp))
            }
            Box(
                Modifier.size(48.dp).clickable(onClickLabel = removeLabel, role = Role.Button, onClick = onRemove),
                contentAlignment = Alignment.Center,
            ) { Text("×", fontSize = 24.sp, color = c.mute) }
        }
    }
}

/** A thin progress meter. */
@Composable
fun Meter(fraction: Float, color: Color = LocalInk.current.ink, modifier: Modifier = Modifier) {
    val c = LocalInk.current
    Box(modifier.fillMaxWidth().height(10.dp).background(c.soft)) {
        Box(Modifier.fillMaxHeight().fillMaxWidth(fraction.coerceIn(0f, 1f)).background(color))
    }
}

@Composable
fun SpacedRow(modifier: Modifier = Modifier, content: @Composable androidx.compose.foundation.layout.RowScope.() -> Unit) {
    Row(modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(10.dp), verticalAlignment = Alignment.CenterVertically, content = content)
}
