package app.kimono.ui

import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.consumeWindowInsets
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.ime
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.input.nestedscroll.NestedScrollConnection
import androidx.compose.ui.input.nestedscroll.NestedScrollSource
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.platform.LocalSoftwareKeyboardController

/*
 * The keyboard, put away the ways people expect: its own key (Search, Done, Go), a tap on
 * nothing in particular, and a drag of the list behind it. Each screen keeps what it's typing
 * above the keyboard itself (imePadding); nothing slides the whole window up.
 */

/** Puts the keyboard away: the field loses focus, so it doesn't spring back. */
@Composable
fun rememberPutAway(): () -> Unit {
    val focus = LocalFocusManager.current
    val keyboard = LocalSoftwareKeyboardController.current
    return remember(focus, keyboard) { { focus.clearFocus(); keyboard?.hide() } }
}

/** For a field whose key only ends the typing (a filter, a search that runs as you type). */
@Composable
fun putAwayActions(): KeyboardActions {
    val away = rememberPutAway()
    return remember(away) { KeyboardActions(onDone = { away() }, onSearch = { away() }, onGo = { away() }, onSend = { away() }) }
}

/**
 * A drag of this list puts the keyboard away, as iOS lists do. Only the person's own drag:
 * a list scrolling a field into view, or settling after a fling, leaves it be.
 */
@Composable
fun Modifier.keyboardAwayOnDrag(): Modifier {
    val away = rememberPutAway()
    val up = rememberUpdatedState(WindowInsets.ime.getBottom(LocalDensity.current) > 0)
    val connection = remember(away) {
        object : NestedScrollConnection {
            override fun onPreScroll(available: Offset, source: NestedScrollSource): Offset {
                if (up.value && source == NestedScrollSource.UserInput && available.y != 0f) away()
                return Offset.Zero
            }
        }
    }
    return nestedScroll(connection)
}

/**
 * A tap on bare paper puts the keyboard away. The app's screens get this from the frame; a
 * sheet or a dialog is a window of its own and takes it here.
 */
@Composable
fun Modifier.keyboardAwayOnTap(): Modifier {
    val focus = LocalFocusManager.current
    return pointerInput(focus) { detectTapGestures { focus.clearFocus() } }
}

/**
 * A screen's body under its Scaffold: padded by the bars, then by whatever of the keyboard
 * the frame hasn't already made room for, so it ends on the keyboard's top and never twice.
 */
fun Modifier.aboveKeyboard(padding: androidx.compose.foundation.layout.PaddingValues): Modifier =
    this.padding(padding).consumeWindowInsets(padding).imePadding()
