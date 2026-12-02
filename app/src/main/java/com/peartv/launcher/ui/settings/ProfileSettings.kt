package com.peartv.launcher.ui.settings

import android.content.Context
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.TextRange
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.text.input.TextFieldValue
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import androidx.tv.material3.Button
import androidx.tv.material3.ButtonDefaults
import androidx.tv.material3.MaterialTheme
import androidx.tv.material3.Text
import com.peartv.launcher.ui.controlcenter.Profile

/** The picture colour as a Settings value, so it can be chosen from a picker page. */
internal val ProfileColourSetting = object : Setting<String> {
    override fun read(context: Context): String? = Profile.apply { load(context) }.colourName
    override fun write(context: Context, value: String): Boolean {
        Profile.chooseColour(context, value)
        return true
    }
}

/** The picture style (initial or silhouette) as a Settings value. */
internal val ProfileStyleSetting = object : Setting<String> {
    override fun read(context: Context): String? = Profile.apply { load(context) }.style
    override fun write(context: Context, value: String): Boolean {
        Profile.chooseStyle(context, value)
        return true
    }
}

/** A focused button is solid white with dark text, as everywhere else in Settings. */
private val EntryButtonColors @Composable get() = ButtonDefaults.colors(
    focusedContainerColor = Color.White,
    focusedContentColor = Color(0xFF111111),
)

/** Asks for the profile's name with the on-screen keyboard; [close] leaves without or after saving. */
@Composable
fun ProfileNameEntry(close: () -> Unit) {
    val context = LocalContext.current
    val initial = remember { Profile.apply { load(context) }.name }
    var text by remember { mutableStateOf(TextFieldValue(initial, TextRange(initial.length))) }
    val field = remember { FocusRequester() }
    val save = {
        Profile.rename(context, text.text)
        close()
    }

    Dialog(
        onDismissRequest = close,
        properties = DialogProperties(dismissOnBackPress = true, dismissOnClickOutside = false, usePlatformDefaultWidth = false),
    ) {
        Column(
            modifier = Modifier
                .width(480.dp)
                .clip(RoundedCornerShape(20.dp))
                .background(MaterialTheme.colorScheme.surface)
                .padding(24.dp),
        ) {
            Text(text = "Name", style = MaterialTheme.typography.titleMedium, color = MaterialTheme.colorScheme.onSurface)
            BasicTextField(
                value = text,
                onValueChange = { if (it.text.length <= Profile.MaxNameLength) text = it },
                singleLine = true,
                textStyle = TextStyle(color = MaterialTheme.colorScheme.onSurface, fontSize = 18.sp),
                cursorBrush = SolidColor(MaterialTheme.colorScheme.onSurface),
                keyboardOptions = KeyboardOptions(capitalization = KeyboardCapitalization.Words, imeAction = ImeAction.Done),
                keyboardActions = KeyboardActions(onDone = { save() }),
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(top = 12.dp, bottom = 20.dp)
                    .clip(RoundedCornerShape(10.dp))
                    .background(MaterialTheme.colorScheme.surfaceVariant)
                    .padding(horizontal = 14.dp, vertical = 12.dp)
                    .focusRequester(field),
            )
            Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                Button(onClick = close, colors = EntryButtonColors) { Text("Cancel") }
                Button(onClick = { save() }, colors = EntryButtonColors) { Text("Save") }
            }
        }
    }

    LaunchedEffect(Unit) { field.requestFocus() }
}
