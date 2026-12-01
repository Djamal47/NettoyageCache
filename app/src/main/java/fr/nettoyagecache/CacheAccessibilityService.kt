
package fr.nettoyagecache

import android.accessibilityservice.AccessibilityService
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Handler
import android.os.Looper
import android.provider.Settings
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
        const val STAGE_TIME = "stage_time"

        fun launchNext(context: Context) {
            val prefs = context.getSharedPreferences(
                PREFS, Context.MODE_PRIVATE
            )

            if (!prefs.getBoolean(RUNNING, false)) return

            val queue = prefs.getString(QUEUE, "") ?: ""

            val packages = queue
                .split("\n")
                .filter { it.isNotBlank() }

            if (packages.isEmpty()) {
                prefs.edit()
                    .putBoolean(RUNNING, false)
                    .apply()
                return
            }

            val next = packages.first()

            prefs.edit()
                .putString(QUEUE, packages.drop(1).joinToString("\n"))
                .putString(CURRENT, next)
                .putInt(STAGE, 0)
                .putLong(STAGE_TIME, System.currentTimeMillis())
                .apply()

            val intent = Intent(
                Settings.ACTION_APPLICATION_DETAILS_SETTINGS,
                Uri.parse("package:$next")
            ).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)

            context.startActivity(intent)
        }
    }

    private val handler = Handler(Looper.getMainLooper())

    private var scanRunnable: Runnable? = null
    private var finishing = false

    override fun onAccessibilityEvent(event: AccessibilityEvent?) {

        val prefs = getSharedPreferences(PREFS, MODE_PRIVATE)

        if (!prefs.getBoolean(RUNNING, false)) return

        if (event?.packageName?.toString() != "com.android.settings") {
            return
        }

        scheduleScan(350)
    }

    private fun scheduleScan(delay: Long) {

        scanRunnable?.let { handler.removeCallbacks(it) }

        scanRunnable = Runnable {
            inspectCurrentScreen()
        }

        handler.postDelayed(scanRunnable!!, delay)
    }

    private fun inspectCurrentScreen() {

        val prefs = getSharedPreferences(PREFS, MODE_PRIVATE)

        if (!prefs.getBoolean(RUNNING, false)) return
        if (finishing) return

        val root = rootInActiveWindow

        if (root == null) {
            scheduleScan(500)
            return
        }

        if (root.packageName?.toString() != "com.android.settings") {
            scheduleScan(500)
            return
        }

        val stage = prefs.getInt(STAGE, 0)
        val startTime = prefs.getLong(STAGE_TIME, 0L)
        val elapsed = System.currentTimeMillis() - startTime

        when (stage) {

            // ETAPE 1 : rechercher la rubrique stockage
            0 -> {

                val storage = findClickable(
                    root,
                    listOf(
                        "Espace de stockage et cache",
                        "Espaces de stockage et cache",
                        "Stockage et cache",
                        "Espace de stockage",
                        "Stockage",
                        "Storage & cache",
                        "Storage"
                    )
                )

                if (storage != null) {

                    prefs.edit()
                        .putInt(STAGE, 1)
                        .putLong(STAGE_TIME, System.currentTimeMillis())
                        .apply()

                    storage.performAction(
                        AccessibilityNodeInfo.ACTION_CLICK
                    )

                    scheduleScan(900)
                    return
                }

                // Application sans rubrique stockage accessible
                if (elapsed > 7000) {
                    finishCurrent()
                    return
                }

                scheduleScan(500)
            }

            // ETAPE 2 : rechercher le bouton vider le cache
            1 -> {

                val clearButton = findClickable(
                    root,
                    listOf(
                        "Vider le cache",
                        "Effacer le cache",
                        "Clear cache"
                    )
                )

                if (clearButton != null) {

                    if (clearButton.isEnabled) {

                        prefs.edit()
                            .putInt(STAGE, 2)
                            .apply()

                        clearButton.performAction(
                            AccessibilityNodeInfo.ACTION_CLICK
                        )

                        // Laisser Android terminer le nettoyage
                        scheduleFinish(1000)
                        return

                    } else {

                        // Cache vide ou bouton désactivé
                        finishCurrent()
                        return
                    }
                }

                // Aucun bouton : attendre le chargement de la page
                // puis passer à l'application suivante.
                if (elapsed > 5000) {
                    finishCurrent()
                    return
                }

                scheduleScan(500)
            }

            // ETAPE 3 : nettoyage terminé
            2 -> {
                finishCurrent()
            }
        }
    }

    private fun findClickable(
        root: AccessibilityNodeInfo,
        labels: List<String>
    ): AccessibilityNodeInfo? {

        for (label in labels) {

            val nodes = root.findAccessibilityNodeInfosByText(label)

            for (node in nodes) {

                var current: AccessibilityNodeInfo? = node

                while (current != null) {

                    if (current.isClickable && current.isEnabled) {
                        return current
                    }

                    current = current.parent
                }
            }
        }

        return null
    }

    private fun scheduleFinish(delay: Long) {

        handler.postDelayed({
            finishCurrent()
        }, delay)
    }

    private fun finishCurrent() {

        if (finishing) return

        finishing = true

        val prefs = getSharedPreferences(PREFS, MODE_PRIVATE)

        if (!prefs.getBoolean(RUNNING, false)) {
            finishing = false
            return
        }

        val done = prefs.getInt(DONE, 0) + 1

        prefs.edit()
            .putInt(DONE, done)
            .putInt(STAGE, 0)
            .apply()

        // Revenir à la fiche de l'application
        performGlobalAction(GLOBAL_ACTION_BACK)

        handler.postDelayed({

            finishing = false

            if (prefs.getBoolean(RUNNING, false)) {
                launchNext(this)
            }

        }, 1200)
    }

    override fun onInterrupt() {

        handler.removeCallbacksAndMessages(null)

        getSharedPreferences(PREFS, MODE_PRIVATE)
            .edit()
            .putBoolean(RUNNING, false)
            .apply()
    }

    override fun onDestroy() {

        handler.removeCallbacksAndMessages(null)
        super.onDestroy()
    }
}
