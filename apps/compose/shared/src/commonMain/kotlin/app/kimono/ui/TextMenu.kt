package app.kimono.ui

import androidx.compose.ui.Modifier

/**
 * Puts Reply in the system's own menu for selected text where the system draws
 * that menu itself (Android), and does nothing where Kimono draws its own (iOS).
 * [onReply] gets the menu's Copy, to take the selected words with.
 */
expect fun Modifier.replyInTextMenu(onReply: (copy: () -> Unit) -> Unit): Modifier

/**
 * Puts Paste file in the writing box's own menu while a picture or file is copied, where the system
 * draws that menu itself (Android); elsewhere the attach menu's Paste does it.
 */
expect fun Modifier.pasteFilesInTextMenu(canPaste: () -> Boolean, onPaste: () -> Unit): Modifier
