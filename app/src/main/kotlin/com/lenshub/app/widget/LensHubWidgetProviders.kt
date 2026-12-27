package com.lenshub.app.widget

import android.appwidget.AppWidgetManager
import android.appwidget.AppWidgetProvider
import android.content.Context
import android.content.Intent
import com.lenshub.domain.repository.AppRegistryRepository
import com.lenshub.domain.repository.LensBridgeDispatcher
import com.lenshub.domain.repository.PackageInspector
import com.lenshub.domain.repository.WidgetRefresher
import dagger.hilt.android.AndroidEntryPoint
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch
import javax.inject.Inject

abstract class BaseLensHubWidgetProvider : AppWidgetProvider() {

    @Inject lateinit var widgetRefresher: WidgetRefresher
    @Inject lateinit var appRegistry: AppRegistryRepository
    @Inject lateinit var packageInspector: PackageInspector
    @Inject lateinit var bridgeDispatcher: LensBridgeDispatcher

    override fun onUpdate(context: Context, appWidgetManager: AppWidgetManager, appWidgetIds: IntArray) {
        super.onUpdate(context, appWidgetManager, appWidgetIds)
        val pending = goAsync()
        sharedScope.launch {
            try {
                widgetRefresher.refreshAllNow()
            } finally {
                pending.finish()
            }
        }
    }

    override fun onReceive(context: Context, intent: Intent) {
        super.onReceive(context, intent)
        if (intent.action == LensHubWidgetUpdater.ACTION_REFRESH_WIDGETS) {
            val pending = goAsync()
            sharedScope.launch {
                try {
                    val apps = appRegistry.getApps().filter { it.enabled && it.id != "lenshub" }
                    for (app in apps) {
                        if (packageInspector.isPackageInstalled(app.packageName)) {
                            bridgeDispatcher.requestSummaryPulse(app)
                        }
                    }
                    widgetRefresher.refreshAllNow()
                } finally {
                    pending.finish()
                }
            }
        }
    }

    private companion object {
        val sharedScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    }
}

@AndroidEntryPoint
class LensHubCompactWidgetProvider : BaseLensHubWidgetProvider()

@AndroidEntryPoint
class LensHubMediumWidgetProvider : BaseLensHubWidgetProvider()

@AndroidEntryPoint
class LensHubStripWidgetProvider : BaseLensHubWidgetProvider()

@AndroidEntryPoint
class LensHubCommandWidgetProvider : BaseLensHubWidgetProvider()
