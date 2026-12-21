package com.pocketagent.app.accessibility

import android.accessibilityservice.AccessibilityService
import android.accessibilityservice.GestureDescription
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.Path
import android.graphics.Rect
import android.os.Build
import android.os.Bundle
import android.util.Base64
import android.util.DisplayMetrics
import android.view.Display
import android.view.WindowManager
import android.view.accessibility.AccessibilityEvent
import android.view.accessibility.AccessibilityNodeInfo
import com.pocketagent.app.agent.AgentState
import com.pocketagent.app.data.ScreenSnapshot
import com.pocketagent.app.data.UiElement
import com.pocketagent.app.security.SecurityPolicy
import kotlinx.coroutines.suspendCancellableCoroutine
import java.io.ByteArrayOutputStream
import kotlin.coroutines.resume

class PocketAccessibilityService : AccessibilityService() {

    private var cachedNodes = mutableMapOf<Int, AccessibilityNodeInfo>()

    override fun onServiceConnected() {
        super.onServiceConnected()
        instance = this
        AgentState.update { it.copy(accessibilityConnected = true) }
    }

    override fun onAccessibilityEvent(event: AccessibilityEvent?) {
        // On-demand capture only — saves battery and prevents background screen reading.
    }

    override fun onInterrupt() {
        AgentState.clearGuide()
    }

    override fun onDestroy() {
        clearCachedNodes()
        if (instance === this) {
            instance = null
        }
        AgentState.update { it.copy(accessibilityConnected = false) }
        super.onDestroy()
    }

    private fun clearCachedNodes() {
        cachedNodes.values.forEach { node ->
            runCatching { node.recycle() }
        }
        cachedNodes.clear()
    }

    suspend fun captureSnapshot(
        includeScreenshot: Boolean,
        userBlockedPackages: Set<String>
    ): ScreenSnapshot? {
        val root = rootInActiveWindow ?: return null
        val size = currentScreenSize()
        val pkg = root.packageName?.toString().orEmpty()

        clearCachedNodes()

        // Hard stop BEFORE walking UI tree or taking any screenshot on protected/blocked apps.
        if (SecurityPolicy.isPackageBlocked(pkg, userBlockedPackages)) {
            runCatching { root.recycle() }
            return ScreenSnapshot(
                packageName = pkg,
                width = size.first,
                height = size.second,
                elements = emptyList(),
                screenshotJpegBase64 = null
            )
        }

        val rawElements = mutableListOf<UiElement>()
        var nextId = 0

        fun walk(node: AccessibilityNodeInfo?, depth: Int) {
            if (node == null || depth > 18 || nextId >= 95) return
            if (!node.isVisibleToUser) return

            val rect = Rect()
            node.getBoundsInScreen(rect)
            val validBounds = rect.width() > 6 && rect.height() > 6 &&
                rect.bottom > 0 && rect.right > 0 &&
                rect.top < size.second && rect.left < size.first

            val text = node.text?.toString()?.trim().orEmpty()
            val desc = node.contentDescription?.toString()?.trim().orEmpty()
            val viewId = node.viewIdResourceName?.trim().orEmpty()
            val isPassword = node.isPassword
            val interesting = validBounds && (
                node.isClickable ||
                    node.isEditable ||
                    node.isScrollable ||
                    isPassword ||
                    text.isNotEmpty() ||
                    desc.isNotEmpty()
                )

            if (interesting) {
                val id = nextId++
                cachedNodes[id] = AccessibilityNodeInfo.obtain(node)
                val shortClass = node.className?.toString()?.substringAfterLast(".") ?: "View"
                rawElements.add(
                    UiElement(
                        id = id,
                        text = if (isPassword) "[REDACTED_PASSWORD]" else text,
                        contentDesc = if (isPassword) "[REDACTED_PASSWORD]" else desc,
                        viewId = viewId,
                        role = shortClass,
                        bounds = Rect(rect),
                        clickable = node.isClickable,
                        editable = node.isEditable,
                        scrollable = node.isScrollable,
                        password = isPassword
                    )
                )
            }

            val count = node.childCount
            for (i in 0 until count) {
                val child = node.getChild(i) ?: continue
                walk(child, depth + 1)
                runCatching { child.recycle() }
            }
        }

        walk(root, 0)
        runCatching { root.recycle() }

        val sanitized = SecurityPolicy.sanitizeElementsForCloud(rawElements)
        val rawSnap = ScreenSnapshot(
            packageName = pkg,
            width = size.first,
            height = size.second,
            elements = sanitized,
            screenshotJpegBase64 = null
        )

        // Never capture or upload screenshots on credential/PIN/password/OTP screens.
        val sensitiveReason = SecurityPolicy.isSensitiveCredentialScreen(rawSnap)
        val shotBase64 = if (includeScreenshot && sensitiveReason == null && Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            takeCompressedScreenshotBase64()
        } else {
            null
        }

        return rawSnap.copy(screenshotJpegBase64 = shotBase64)
    }

    fun findElementBounds(id: Int?): Rect? {
        if (id == null) return null
        val node = cachedNodes[id] ?: return null
        val rect = Rect()
        node.getBoundsInScreen(rect)
        return if (rect.isEmpty) null else rect
    }

    fun isPasswordElement(id: Int?): Boolean {
        if (id == null) return false
        return cachedNodes[id]?.isPassword == true
    }

    suspend fun tapById(id: Int): Boolean {
        val node = cachedNodes[id] ?: return false
        if (node.isPassword) return false
        if (node.isClickable && node.performAction(AccessibilityNodeInfo.ACTION_CLICK)) {
            return true
        }
        var parent = node.parent
        var hops = 0
        while (parent != null && hops < 3) {
            if (parent.isClickable && parent.performAction(AccessibilityNodeInfo.ACTION_CLICK)) {
                runCatching { parent.recycle() }
                return true
            }
            val next = parent.parent
            runCatching { parent.recycle() }
            parent = next
            hops++
        }
        val rect = Rect()
        node.getBoundsInScreen(rect)
        return if (!rect.isEmpty) tapCoordinates(rect.centerX(), rect.centerY()) else false
    }

    suspend fun tapCoordinates(x: Int, y: Int): Boolean {
        val path = Path().apply { moveTo(x.toFloat(), y.toFloat()) }
        val stroke = GestureDescription.StrokeDescription(path, 0L, 85L)
        val gesture = GestureDescription.Builder().addStroke(stroke).build()
        return dispatchGestureSuspend(gesture)
    }

    suspend fun typeInto(id: Int?, value: String): Boolean {
        val target = when {
            id != null -> cachedNodes[id]
            else -> rootInActiveWindow?.findFocus(AccessibilityNodeInfo.FOCUS_INPUT)
        } ?: return false

        // Hard security block: never type into password or PIN fields.
        if (target.isPassword) return false

        target.performAction(AccessibilityNodeInfo.ACTION_FOCUS)
        target.performAction(AccessibilityNodeInfo.ACTION_CLICK)

        val args = Bundle().apply {
            putCharSequence(AccessibilityNodeInfo.ACTION_ARGUMENT_SET_TEXT_CHARSEQUENCE, value)
        }
        if (target.performAction(AccessibilityNodeInfo.ACTION_SET_TEXT, args)) {
            return true
        }

        // Clipboard paste fallback for custom editors (cleared quickly isn't possible safely without racing app paste).
        val cm = getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
        cm.setPrimaryClip(ClipData.newPlainText("PocketAgent", value))
        return target.performAction(AccessibilityNodeInfo.ACTION_PASTE)
    }

    suspend fun scrollScreen(direction: String): Boolean {
        val (w, h) = currentScreenSize()
        val cx = w / 2f
        val cy = h / 2f
        val (sx, sy, ex, ey) = when (direction.lowercase()) {
            "up" -> arrayOf(cx, h * 0.30f, cx, h * 0.78f)
            "left" -> arrayOf(w * 0.20f, cy, w * 0.85f, cy)
            "right" -> arrayOf(w * 0.85f, cy, w * 0.20f, cy)
            else -> arrayOf(cx, h * 0.78f, cx, h * 0.30f)
        }
        val path = Path().apply {
            moveTo(sx, sy)
            lineTo(ex, ey)
        }
        val stroke = GestureDescription.StrokeDescription(path, 0L, 300L)
        val gesture = GestureDescription.Builder().addStroke(stroke).build()
        return dispatchGestureSuspend(gesture)
    }

    fun performNavAction(action: String): Boolean {
        val code = when (action.lowercase()) {
            "back" -> GLOBAL_ACTION_BACK
            "home" -> GLOBAL_ACTION_HOME
            "recents" -> GLOBAL_ACTION_RECENTS
            "notifications" -> GLOBAL_ACTION_NOTIFICATIONS
            else -> return false
        }
        return performGlobalAction(code)
    }

    fun launchAppByName(requested: String, userBlockedPackages: Set<String>): Boolean {
        val query = requested.trim().lowercase()
        if (query.isEmpty()) return false
        if (SecurityPolicy.isAppLaunchBlocked(query, userBlockedPackages = userBlockedPackages)) {
            return false
        }

        val pm = packageManager
        val intent = Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LAUNCHER)
        val matches = pm.queryIntentActivities(intent, 0)
        val exact = matches.firstOrNull {
            it.loadLabel(pm).toString().lowercase() == query ||
                it.activityInfo.packageName.lowercase() == query
        }
        val partial = exact ?: matches.firstOrNull {
            it.loadLabel(pm).toString().lowercase().contains(query) ||
                it.activityInfo.packageName.lowercase().contains(query)
        } ?: return false

        val pkg = partial.activityInfo.packageName
        val label = partial.loadLabel(pm).toString()
        if (SecurityPolicy.isAppLaunchBlocked(query, pkg, label, userBlockedPackages)) {
            return false
        }

        val launch = pm.getLaunchIntentForPackage(pkg) ?: return false
        launch.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        startActivity(launch)
        return true
    }

    @Suppress("DEPRECATION")
    private fun currentScreenSize(): Pair<Int, Int> {
        val wm = getSystemService(Context.WINDOW_SERVICE) as WindowManager
        return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            val b = wm.currentWindowMetrics.bounds
            b.width() to b.height()
        } else {
            val metrics = DisplayMetrics()
            wm.defaultDisplay.getRealMetrics(metrics)
            metrics.widthPixels to metrics.heightPixels
        }
    }

    private suspend fun dispatchGestureSuspend(gesture: GestureDescription): Boolean {
        return suspendCancellableCoroutine { cont ->
            val dispatched = dispatchGesture(
                gesture,
                object : GestureResultCallback() {
                    override fun onCompleted(gestureDescription: GestureDescription?) {
                        if (cont.isActive) cont.resume(true)
                    }

                    override fun onCancelled(gestureDescription: GestureDescription?) {
                        if (cont.isActive) cont.resume(false)
                    }
                },
                null
            )
            if (!dispatched && cont.isActive) {
                cont.resume(false)
            }
        }
    }

    private suspend fun takeCompressedScreenshotBase64(): String? {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.R) return null
        return suspendCancellableCoroutine { cont ->
            runCatching {
                takeScreenshot(
                    Display.DEFAULT_DISPLAY,
                    mainExecutor,
                    object : TakeScreenshotCallback {
                        override fun onSuccess(result: ScreenshotResult) {
                            val encoded = runCatching {
                                val hwBitmap = Bitmap.wrapHardwareBuffer(
                                    result.hardwareBuffer,
                                    result.colorSpace
                                )
                                result.hardwareBuffer.close()
                                val soft = hwBitmap?.copy(Bitmap.Config.ARGB_8888, false)
                                hwBitmap?.recycle()
                                if (soft == null) return@runCatching null

                                val maxW = 640
                                val scaled = if (soft.width > maxW) {
                                    val ratio = maxW.toFloat() / soft.width.toFloat()
                                    val targetH = (soft.height * ratio).toInt().coerceAtLeast(1)
                                    Bitmap.createScaledBitmap(soft, maxW, targetH, true).also {
                                        soft.recycle()
                                    }
                                } else {
                                    soft
                                }
                                val out = ByteArrayOutputStream()
                                scaled.compress(Bitmap.CompressFormat.JPEG, 55, out)
                                scaled.recycle()
                                Base64.encodeToString(out.toByteArray(), Base64.NO_WRAP)
                            }.getOrNull()
                            if (cont.isActive) cont.resume(encoded)
                        }

                        override fun onFailure(errorCode: Int) {
                            if (cont.isActive) cont.resume(null)
                        }
                    }
                )
            }.onFailure {
                if (cont.isActive) cont.resume(null)
            }
        }
    }

    companion object {
        @Volatile
        var instance: PocketAccessibilityService? = null
            private set
    }
}
