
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
import java.util.Locale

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
            val prefs = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)

            if (!prefs.getBoolean(RUNNING, false)) return

            val queue = prefs.getString(QUEUE, "") ?: ""
            val packages = queue.split("\n").filter { it.isNotBlank() }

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
    private var finishRunnable: Runnable? = null
    private var nextRunnable: Runnable? = null

    private var finishing = false

    override fun onAccessibilityEvent(event: AccessibilityEvent?) {
        val prefs = getSharedPreferences(PREFS, MODE_PRIVATE)

        if (!prefs.getBoolean(RUNNING, false)) return

        if (event?.packageName?.toString() != "com.android.settings") {
            return
        }

        if (prefs.getInt(STAGE, 0) == 2) return

        scheduleScan(400)
    }

    private fun scheduleScan(delay: Long) {
        scanRunnable?.let { handler.removeCallbacks(it) }

        val runnable = Runnable {
            scanRunnable = null
            inspectCurrentScreen()
        }

        scanRunnable = runnable
        handler.postDelayed(runnable, delay)
    }

    private fun scheduleFinish(delay: Long) {
        finishRunnable?.let { handler.removeCallbacks(it) }

        val runnable = Runnable {
            finishRunnable = null
            finishCurrent()
        }

        finishRunnable = runnable
        handler.postDelayed(runnable, delay)
    }

    private fun inspectCurrentScreen() {
        val prefs = getSharedPreferences(PREFS, MODE_PRIVATE)

        if (!prefs.getBoolean(RUNNING, false) || finishing) return

        val root = rootInActiveWindow

        if (root == null ||
            root.packageName?.toString() != "com.android.settings"
        ) {
            scheduleScan(500)
            return
        }

        val stage = prefs.getInt(STAGE, 0)
        val startTime = prefs.getLong(STAGE_TIME, 0L)
        val elapsed = System.currentTimeMillis() - startTime

        when (stage) {

            // ÉTAPE 1 : ouvrir « Espace de stockage et cache »
            0 -> {
                val storageNode = findNodeByLabel(
                    root,
                    "Espace de stockage et cache"
                )

                if (storageNode != null) {
                    val clickable = findClickableAncestor(storageNode)

                    if (clickable != null && clickable.isEnabled) {
                        val success = clickable.performAction(
                            AccessibilityNodeInfo.ACTION_CLICK
                        )

                        if (success) {
                            prefs.edit()
                                .putInt(STAGE, 1)
                                .putLong(
                                    STAGE_TIME,
                                    System.currentTimeMillis()
                                )
                                .apply()

                            scheduleScan(1000)
                            return
                        }
                    }
                }

                // Si la rubrique n'est pas accessible, passer à la suite.
                if (elapsed > 8000) {
                    finishCurrent()
                    return
                }

                scheduleScan(500)
            }

            // ÉTAPE 2 : rechercher « Vider le cache »
            1 -> {
                val cacheNode = findNodeByLabel(
                    root,
                    "Vider le cache"
                )

                if (cacheNode != null) {
                    val clickable = findClickableAncestor(cacheNode)

                    if (clickable != null) {

                        // Ne cliquer que si le bouton est actif.
                        if (clickable.isEnabled) {
                            val success = clickable.performAction(
                                AccessibilityNodeInfo.ACTION_CLICK
                            )

                            if (success) {
                                prefs.edit()
                                    .putInt(STAGE, 2)
                                    .putLong(
                                        STAGE_TIME,
                                        System.currentTimeMillis()
                                    )
                                    .apply()

                                // Laisser Android terminer l'effacement.
                                scheduleFinish(1300)
                                return
                            }
                        } else {
                            // Bouton désactivé : cache probablement vide.
                            finishCurrent()
                            return
                        }
                    }
                }

                // Si le bouton n'apparaît pas, attendre le chargement.
                // Puis passer à l'application suivante.
                if (elapsed > 7000) {
                    finishCurrent()
                    return
                }

                scheduleScan(500)
            }

            // ÉTAPE 3 : nettoyage effectué
            2 -> {
                // Le traitement est déjà programmé.
                return
            }
        }
    }

    private fun findNodeByLabel(
        root: AccessibilityNodeInfo,
        label: String
    ): AccessibilityNodeInfo? {

        val target = normalize(label)
        val nodeText = normalize(root.text?.toString() ?: "")
        val description = normalize(
            root.contentDescription?.toString() ?: ""
        )

        if (nodeText.contains(target) || description.contains(target)) {
            return root
        }

        for (i in 0 until root.childCount) {
            val child = root.getChild(i) ?: continue

            val result = findNodeByLabel(child, label)

            if (result != null) return result
        }

        return null
    }

    private fun findClickableAncestor(
        node: AccessibilityNodeInfo
    ): AccessibilityNodeInfo? {

        var current: AccessibilityNodeInfo? = node

        while (current != null) {
            if (current.isClickable) {
                return current
            }

            current = current.parent
        }

        return null
    }

    private fun normalize(value: String): String {
        return value
            .lowercase(Locale.ROOT)
            .replace("\n", " ")
            .replace(Regex("\\s+"), " ")
            .trim()
    }

    private fun finishCurrent() {
        if (finishing) return

        finishing = true

        scanRunnable?.let { handler.removeCallbacks(it) }
        finishRunnable?.let { handler.removeCallbacks(it) }

        scanRunnable = null
        finishRunnable = null

        val prefs = getSharedPreferences(PREFS, MODE_PRIVATE)

        if (!prefs.getBoolean(RUNNING, false)) {
            finishing = false
            return
        }

        val done = prefs.getInt(DONE, 0) + 1

        prefs.edit()
            .putInt(DONE, done)
            .putInt(STAGE, 3)
            .apply()

        // Revenir à l'écran précédent.
        performGlobalAction(GLOBAL_ACTION_BACK)

        nextRunnable?.let { handler.removeCallbacks(it) }

        val runnable = Runnable {
            nextRunnable = null
            finishing = false

            if (prefs.getBoolean(RUNNING, false)) {
                launchNext(this)
            }
        }

        nextRunnable = runnable
        handler.postDelayed(runnable, 1200)
    }

    override fun onInterrupt() {
        handler.removeCallbacksAndMessages(null)

        scanRunnable = null
        finishRunnable = null
        nextRunnable = null
        finishing = false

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
