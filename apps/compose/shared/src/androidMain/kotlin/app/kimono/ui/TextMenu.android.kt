package app.kimono.ui

import androidx.compose.foundation.text.contextmenu.builder.item
import androidx.compose.foundation.text.contextmenu.data.TextContextMenuItem
import androidx.compose.foundation.text.contextmenu.data.TextContextMenuKeys
import androidx.compose.foundation.text.contextmenu.modifier.appendTextContextMenuComponents
import androidx.compose.foundation.text.contextmenu.modifier.filterTextContextMenuComponents
import androidx.compose.ui.Modifier
import android.content.Context
import android.graphics.Rect
import android.view.ActionMode
import android.view.Menu
import android.view.MenuItem
import android.view.View
import android.widget.FrameLayout
import java.lang.reflect.InvocationTargetException
import java.lang.reflect.Proxy

private const val ReplyLabel = "Reply"
private const val PasteFileLabel = "Paste file"

/* Kimono's items and the phone's own each sits beside */
private val beside = mapOf(ReplyLabel to android.R.id.copy, PasteFileLabel to android.R.id.paste)

/**
 * Holds the app's Compose view. Compose can only add to the end of the phone's text menu, after
 * Translate, Share and whatever else the phone lists, and the phone folds what doesn't fit its
 * first row into the list behind the three dots. The menu passes through here as it opens, so
 * Reply is moved up beside Copy, and Paste file beside Paste.
 */
class TextMenuHost(context: Context) : FrameLayout(context) {
    override fun startActionModeForChild(originalView: View, callback: ActionMode.Callback, type: Int): ActionMode? =
        super.startActionModeForChild(originalView, if (type == ActionMode.TYPE_FLOATING) KimonoItemsUp(callback) else callback, type)
}

private class KimonoItemsUp(private val to: ActionMode.Callback) : ActionMode.Callback2() {
    override fun onCreateActionMode(mode: ActionMode, menu: Menu) = to.onCreateActionMode(mode, movingUp(menu))
    override fun onPrepareActionMode(mode: ActionMode, menu: Menu) = to.onPrepareActionMode(mode, movingUp(menu))
    override fun onActionItemClicked(mode: ActionMode, item: MenuItem) = to.onActionItemClicked(mode, item)
    override fun onDestroyActionMode(mode: ActionMode) = to.onDestroyActionMode(mode)
    override fun onGetContentRect(mode: ActionMode, view: View, outRect: Rect) {
        if (to is ActionMode.Callback2) to.onGetContentRect(mode, view, outRect) else super.onGetContentRect(mode, view, outRect)
    }
}

/* The menu as Compose fills it: every item's place doubled, which leaves the place after each free for the Kimono item that belongs there. */
private fun movingUp(menu: Menu): Menu {
    val placed = HashMap<Int, Int>()
    return Proxy.newProxyInstance(Menu::class.java.classLoader, arrayOf(Menu::class.java)) { _, method, given ->
        val args = given ?: emptyArray()
        if (method.name == "clear") placed.clear()
        if (method.name == "add" && args.size == 4 && args[3] is CharSequence) {
            val place = args[2] as Int
            placed[args[1] as Int] = place
            val after = beside[args[3].toString()]?.let { placed[it] }
            args[2] = if (after != null) after * 2 + 1 else place * 2
        }
        try { method.invoke(menu, *args) } catch (e: InvocationTargetException) { throw e.targetException }
    } as Menu
}

private object ReplyKey

/* Android's text menu never asks LocalTextToolbar, so Reply joins its items (TextMenuHost moves it up beside Copy); Copy is kept as the menu builds to take the words with. */
actual fun Modifier.replyInTextMenu(onReply: (copy: () -> Unit) -> Unit): Modifier {
    var copy: TextContextMenuItem? = null
    return this
        .filterTextContextMenuComponents { if (it.key == TextContextMenuKeys.CopyKey && it is TextContextMenuItem) copy = it; true }
        .appendTextContextMenuComponents {
            item(ReplyKey, ReplyLabel) {
                val session = this
                copy?.let { c -> onReply { c.onClick(session) } }
                close()
            }
        }
}

private object PasteFileKey

/* Beside the menu's Paste, which only takes words: a copied screenshot or file goes in as an attachment. */
actual fun Modifier.pasteFilesInTextMenu(canPaste: () -> Boolean, onPaste: () -> Unit): Modifier =
    appendTextContextMenuComponents {
        if (canPaste()) item(PasteFileKey, PasteFileLabel) { onPaste(); close() }
    }
