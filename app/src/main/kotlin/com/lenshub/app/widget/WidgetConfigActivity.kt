package com.lenshub.app.widget

import android.appwidget.AppWidgetManager
import android.content.Intent
import android.os.Bundle
import androidx.activity.compose.setContent
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.FilterChip
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.fragment.app.FragmentActivity
import androidx.lifecycle.lifecycleScope
import com.lenshub.domain.model.BuiltInSuite
import com.lenshub.domain.model.WidgetConfig
import com.lenshub.domain.model.WidgetThemePreset
import com.lenshub.domain.repository.WidgetConfigRepository
import com.lenshub.domain.repository.WidgetRefresher
import com.lenshub.ui.theme.LensHubTheme
import dagger.hilt.android.AndroidEntryPoint
import kotlinx.coroutines.launch
import javax.inject.Inject

/**
 * Configuration activity for Medium (4×2) and Command (4×3) widgets:
 * pick any 4 suite apps for the pulse tiles, theme preset, and per-widget privacy mask.
 */
@AndroidEntryPoint
class WidgetConfigActivity : FragmentActivity() {

    @Inject lateinit var widgetConfigRepository: WidgetConfigRepository
    @Inject lateinit var widgetRefresher: WidgetRefresher

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setResult(RESULT_CANCELED)
        val appWidgetId = intent?.extras?.getInt(
            AppWidgetManager.EXTRA_APPWIDGET_ID,
            AppWidgetManager.INVALID_APPWIDGET_ID
        ) ?: AppWidgetManager.INVALID_APPWIDGET_ID
        if (appWidgetId == AppWidgetManager.INVALID_APPWIDGET_ID) {
            finish()
            return
        }

        val selectableApps = BuiltInSuite.apps.filter { it.id != "lenshub" }

        setContent {
            var s1 by remember { mutableStateOf("moneylens") }
            var s2 by remember { mutableStateOf("carlens") }
            var s3 by remember { mutableStateOf("careerlens") }
            var s4 by remember { mutableStateOf("batterylens") }
            var preset by remember { mutableStateOf(WidgetThemePreset.SYSTEM) }
            var hidePrivate by remember { mutableStateOf(false) }

            LensHubTheme {
                Scaffold { pad ->
                    Column(
                        modifier = Modifier
                            .fillMaxSize()
                            .padding(pad)
                            .padding(16.dp)
                            .verticalScroll(rememberScrollState()),
                        verticalArrangement = Arrangement.spacedBy(12.dp)
                    ) {
                        Text("Configure LensHub Widget", style = MaterialTheme.typography.titleLarge.copy(fontWeight = FontWeight.Bold))
                        listOf(
                            "Tile 1" to Pair(s1) { v: String -> s1 = v },
                            "Tile 2" to Pair(s2) { v: String -> s2 = v },
                            "Tile 3" to Pair(s3) { v: String -> s3 = v },
                            "Tile 4" to Pair(s4) { v: String -> s4 = v }
                        ).forEach { (title, pair) ->
                            Text(title, style = MaterialTheme.typography.labelLarge)
                            Row(
                                modifier = Modifier.horizontalScroll(rememberScrollState()),
                                horizontalArrangement = Arrangement.spacedBy(6.dp)
                            ) {
                                selectableApps.forEach { app ->
                                    FilterChip(
                                        selected = pair.first == app.id,
                                        onClick = { pair.second(app.id) },
                                        label = { Text(app.displayName) }
                                    )
                                }
                            }
                        }

                        Text("Theme Preset", style = MaterialTheme.typography.labelLarge)
                        Row(
                            modifier = Modifier.horizontalScroll(rememberScrollState()),
                            horizontalArrangement = Arrangement.spacedBy(6.dp)
                        ) {
                            WidgetThemePreset.entries.forEach { p ->
                                FilterChip(selected = preset == p, onClick = { preset = p }, label = { Text(p.label) })
                            }
                        }

                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Text("Mask Money/Career values on this widget")
                            Switch(checked = hidePrivate, onCheckedChange = { hidePrivate = it })
                        }

                        Spacer(Modifier.height(8.dp))
                        Button(
                            modifier = Modifier.fillMaxWidth(),
                            onClick = {
                                lifecycleScope.launch {
                                    widgetConfigRepository.save(
                                        WidgetConfig(
                                            appWidgetId = appWidgetId,
                                            slot1AppId = s1,
                                            slot2AppId = s2,
                                            slot3AppId = s3,
                                            slot4AppId = s4,
                                            themePreset = preset,
                                            hideSensitive = if (hidePrivate) true else null
                                        )
                                    )
                                    widgetRefresher.refreshAllNow()
                                    val result = Intent().putExtra(AppWidgetManager.EXTRA_APPWIDGET_ID, appWidgetId)
                                    setResult(RESULT_OK, result)
                                    finish()
                                }
                            }
                        ) {
                            Text("Save Widget")
                        }
                    }
                }
            }
        }
    }
}
