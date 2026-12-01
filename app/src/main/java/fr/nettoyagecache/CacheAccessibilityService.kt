package fr.nettoyagecache

import android.accessibilityservice.AccessibilityService
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.provider.Settings
import android.os.Handler
import android.os.Looper
import android.view.accessibility.AccessibilityEvent
import android.view.accessibility.AccessibilityNodeInfo

class CacheAccessibilityService : AccessibilityService() {

    companion object {
        const val PREFS = "cache_cleaner"
        const val RUNNING = "running"
        const val DONE = "done"
        const val QUEUE = "queue"
        const val CURRENT = "current"
        const val STAGE = "stage"

        fun launchNext(context: Context) {
            val prefs = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)

            if (!prefs.getBoolean(RUNNING, false)) return

            val queue = prefs.getString(QUEUE, "") ?: ""
            val packages = queue.split("\n").filter { it.isNotBlank() }

            if (packages.isEmpty()) {
                prefs.edit().putBoolean(RUNNING, false).apply()
                return
            }

            val next = packages.first()

            prefs.edit()
                .putString(QUEUE, packages.drop(1).joinToString("\n"))
                .putString(CURRENT, next)
                .putInt(STAGE, 0)
                .apply()

            val intent = Intent(
                Settings.ACTION_APPLICATION_DETAILS_SETTINGS,
                Uri.parse("package:$next")
            ).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)

            context.startActivity(intent)
        }
    }

    private val handler = Handler(Looper.getMainLooper())
    private var processing = false

    private val timeout = Runnable {
        if (processing) finishCurrent()
    }

    override fun onAccessibilityEvent(event: AccessibilityEvent?) {

        val prefs = getSharedPreferences(PREFS, MODE_PRIVATE)

        if (!prefs.getBoolean(RUNNING, false)) return
        if (event?.packageName?.toString() != "com.android.settings") return
        if (processing) return

        val root = rootInActiveWindow ?: return
        val stage = prefs.getInt(STAGE, 0)

        if (stage == 0) {

            val storage = findButton(
                root,
                listOf(
                    "Stockage et cache",
                    "Stockage",
                    "Utilisation du stockage",
                    "Storage & cache",
                    "Storage"
                )
            )

            if (storage != null) {
                processing = true
                prefs.edit().putInt(STAGE, 1).apply()
                storage.performAction(AccessibilityNodeInfo.ACTION_CLICK)
                handler.postDelayed({
                    processing = false
                }, 700)
                return
            }

            val clear = findButton(
                root,
                listOf("Vider le cache", "Clear cache")
            )

            if (clear != null) {
                clickClear(clear)
            } else {
                handler.removeCallbacks(timeout)
                handler.postDelayed(timeout, 1800)
            }

        } else if (stage == 1) {

            val clear = findButton(
                root,
                listOf("Vider le cache", "Clear cache")
            )

            if (clear != null) {
                clickClear(clear)
            } else {
                handler.removeCallbacks(timeout)
                handler.postDelayed(timeout, 1800)
            }
        }
    }

    private fun findButton(
        root: AccessibilityNodeInfo,
        labels: List<String>
    ): AccessibilityNodeInfo? {

        for (label in labels) {
            val nodes = root.findAccessibilityNodeInfosByText(label)

            for (node in nodes) {
                var parent: AccessibilityNodeInfo? = node

                while (parent != null) {
                    if (parent.isClickable && parent.isEnabled) {
                        return parent
                    }
                    parent = parent.parent
                }
            }
        }

        return null
    }

    private fun clickClear(node: AccessibilityNodeInfo) {

        if (processing) return

        processing = true
        handler.removeCallbacks(timeout)

        node.performAction(AccessibilityNodeInfo.ACTION_CLICK)

        handler.postDelayed({
            finishCurrent()
        }, 800)
    }

    private fun finishCurrent() {

        handler.removeCallbacks(timeout)
        processing = false

        val prefs = getSharedPreferences(PREFS, MODE_PRIVATE)

        if (!prefs.getBoolean(RUNNING, false)) return

        val done = prefs.getInt(DONE, 0) + 1
        prefs.edit()
            .putInt(DONE, done)
            .putInt(STAGE, 0)
            .apply()

        performGlobalAction(GLOBAL_ACTION_BACK)

        handler.postDelayed({
            launchNext(this)
        }, 1000)
    }

    override fun onInterrupt() {
        handler.removeCallbacksAndMessages(null)

        getSharedPreferences(PREFS, MODE_PRIVATE)
            .edit()
            .putBoolean(RUNNING, false)
            .apply()
    }
}
