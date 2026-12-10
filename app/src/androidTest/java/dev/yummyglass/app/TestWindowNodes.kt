package dev.yummyglass.app

import android.accessibilityservice.AccessibilityServiceInfo
import android.app.Instrumentation
import android.view.accessibility.AccessibilityNodeInfo
import android.view.accessibility.AccessibilityWindowInfo

internal class TestWindowNodes(private val instrumentation: Instrumentation) : AutoCloseable {
    private val ui = instrumentation.uiAutomation
    private val previousFlags = ui.serviceInfo.flags
    private val packageName = instrumentation.targetContext.packageName

    init {
        ui.serviceInfo = ui.serviceInfo.apply {
            flags = flags or AccessibilityServiceInfo.FLAG_RETRIEVE_INTERACTIVE_WINDOWS
        }
    }

    private fun descendants(node: AccessibilityNodeInfo?): List<AccessibilityNodeInfo> =
        if (node == null) emptyList() else listOf(node) +
            (0 until node.childCount).flatMap { descendants(node.getChild(it)) }

    private fun visible(root: AccessibilityNodeInfo?) = descendants(root).filter {
        it.isVisibleToUser && it.packageName?.toString() == packageName
    }

    fun nodes(): List<AccessibilityNodeInfo> {
        val active = visible(ui.rootInActiveWindow)
        if (active.any { !it.text.isNullOrBlank() }) return active
        // Android 8 can leave the active window on a just-dismissed popup or dialog.
        // Query the top visible application window rather than accepting a missing control.
        return ui.windows.filter { it.type == AccessibilityWindowInfo.TYPE_APPLICATION }
            .sortedByDescending { it.layer }
            .asSequence().map { visible(it.root) }
            .firstOrNull { nodes -> nodes.any { !it.text.isNullOrBlank() } }
            ?: active
    }

    override fun close() {
        ui.serviceInfo = ui.serviceInfo.apply { flags = previousFlags }
    }
}
