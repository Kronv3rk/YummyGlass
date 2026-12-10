package dev.yummyglass.app

import android.view.View
import android.view.ViewGroup
import android.view.Window
import android.widget.FrameLayout
import androidx.core.view.ViewCompat
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.WindowInsetsControllerCompat

internal class EmbeddedFullscreen(
    private val window: Window,
    private val root: FrameLayout,
    private val page: View
) {
    private var video: View? = null
    private var onClosed: (() -> Unit)? = null
    private var previousVisibility = View.VISIBLE
    private var visibleBars = 0
    private var previousBehavior = WindowInsetsControllerCompat.BEHAVIOR_DEFAULT

    val active: Boolean get() = video != null

    fun show(view: View, callback: () -> Unit) {
        if (active || view.parent != null) {
            callback()
            return
        }
        val controller = WindowCompat.getInsetsController(window, root)
        val insets = ViewCompat.getRootWindowInsets(root)
        visibleBars = listOf(WindowInsetsCompat.Type.statusBars(), WindowInsetsCompat.Type.navigationBars())
            .filter { insets?.isVisible(it) != false }.fold(0) { all, type -> all or type }
        previousBehavior = controller.systemBarsBehavior
        previousVisibility = page.visibility
        video = view
        onClosed = callback
        page.visibility = View.GONE
        root.addView(view, FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT))
        controller.systemBarsBehavior = WindowInsetsControllerCompat.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
        controller.hide(WindowInsetsCompat.Type.systemBars())
    }

    fun close(notify: Boolean = true): Boolean {
        val view = video ?: return false
        val callback = onClosed
        video = null
        onClosed = null
        root.removeView(view)
        page.visibility = previousVisibility
        val controller = WindowCompat.getInsetsController(window, root)
        controller.systemBarsBehavior = previousBehavior
        if (visibleBars != 0) controller.show(visibleBars)
        val hidden = WindowInsetsCompat.Type.systemBars() and visibleBars.inv()
        if (hidden != 0) controller.hide(hidden)
        if (notify) callback?.invoke()
        return true
    }
}

internal class EmbeddedPlayerChrome(
    private val fullscreen: EmbeddedFullscreen,
    private val isCurrent: () -> Boolean = { true }
) : android.webkit.WebChromeClient() {
    override fun onShowCustomView(view: View, callback: CustomViewCallback) {
        if (!isCurrent()) return
        fullscreen.show(view) { if (isCurrent()) callback.onCustomViewHidden() }
    }

    override fun onHideCustomView() {
        if (isCurrent()) fullscreen.close()
    }
}
