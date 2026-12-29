
package fr.nettoyagecache

import android.app.Activity
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.pm.ApplicationInfo
import android.os.Bundle
import android.provider.Settings
import android.view.accessibility.AccessibilityManager
import android.widget.Button
import android.widget.LinearLayout
import android.widget.TextView

class MainActivity : Activity() {

    private lateinit var status: TextView

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)

        val layout = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(40, 48, 40, 40)
        }

        val title = TextView(this).apply {
            text = "NETTOYAGE CACHE"
            textSize = 26f
        }

        val description = TextView(this).apply {
            text = "\nNettoyage du cache de tes applications personnelles.\n\nVersion Android 15 – Sans root."
            textSize = 17f
        }

        status = TextView(this).apply {
            text = "\nÉtat : en attente"
            textSize = 16f
        }

        val settingsButton = Button(this).apply {
            text = "ACTIVER L'AUTORISATION"
            setOnClickListener {
                startActivity(
                    Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS)
                )
            }
        }

        val cleanButton = Button(this).apply {
            text = "NETTOYER MES APPLICATIONS"
            textSize = 19f
            setOnClickListener {
                startCleaning()
            }
        }

        val stopButton = Button(this).apply {
            text = "ARRÊTER"
            setOnClickListener {
                getSharedPreferences(
                    CacheAccessibilityService.PREFS,
                    Context.MODE_PRIVATE
                ).edit()
                    .putBoolean(CacheAccessibilityService.RUNNING, false)
                    .apply()

                status.text = "Nettoyage interrompu."
            }
        }

        val warning = TextView(this).apply {
            text = "\nSeules les applications utilisateur sont sélectionnées. Les applications système et leurs mises à jour sont exclues. Aucune donnée personnelle ne doit être supprimée."
            textSize = 13f
        }

        layout.addView(title)
        layout.addView(description)
        layout.addView(status)
        layout.addView(settingsButton)
        layout.addView(cleanButton)
        layout.addView(stopButton)
        layout.addView(warning)

        setContentView(layout)
    }

    private fun startCleaning() {
        if (!isAccessibilityEnabled()) {
            status.text = "Active d'abord l'autorisation."
            startActivity(
                Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS)
            )
            return
        }

        // Applications utilisateur uniquement.
        // Exclusion des applications système préinstallées,
        // y compris celles qui ont reçu une mise à jour.
        val packages = packageManager
            .getInstalledApplications(0)
            .filter { app ->
                app.packageName != packageName &&
                app.enabled &&
                (app.flags and ApplicationInfo.FLAG_SYSTEM) == 0
            }
            .map { it.packageName }
            .distinct()
            .sorted()

        if (packages.isEmpty()) {
            status.text = "Aucune application utilisateur trouvée."
            return
        }

        val prefs = getSharedPreferences(
            CacheAccessibilityService.PREFS,
            Context.MODE_PRIVATE
        )

        prefs.edit()
            .putString(
                CacheAccessibilityService.QUEUE,
                packages.joinToString("\n")
            )
            .putBoolean(CacheAccessibilityService.RUNNING, true)
            .putInt(CacheAccessibilityService.DONE, 0)
            .apply()

        status.text =
            "Nettoyage lancé : ${packages.size} applications utilisateur."

        CacheAccessibilityService.launchNext(this)
    }

    private fun isAccessibilityEnabled(): Boolean {
        val manager =
            getSystemService(ACCESSIBILITY_SERVICE) as AccessibilityManager

        val expected = ComponentName(
            this,
            CacheAccessibilityService::class.java
        )

        return manager
            .getEnabledAccessibilityServiceList(
                android.accessibilityservice.AccessibilityServiceInfo.FEEDBACK_ALL_MASK
            )
            .any {
                it.resolveInfo.serviceInfo.packageName ==
                    expected.packageName &&
                it.resolveInfo.serviceInfo.name ==
                    expected.className
            }
    }
}
