// SPDX-License-Identifier: GPL-3.0-or-later
package io.printme.app.printservice

import android.app.Activity
import android.content.Intent
import android.os.Build
import android.os.Bundle
import android.print.PrintJobInfo
import android.printservice.PrintService
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material3.Button
import androidx.compose.material3.ElevatedCard
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import io.printme.app.prefs.PrintMePreferences
import io.printme.app.ui.SettingsToggleRow
import io.printme.app.ui.theme.PrintMeTheme

/**
 * Advanced Print Options screen opened when the user taps "More options" inside Android's
 * system print dialog.
 */
class PrintOptionsActivity : ComponentActivity() {

    @OptIn(ExperimentalMaterial3Api::class)
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        val prefs = PrintMePreferences(this)
        val jobInfo: PrintJobInfo? = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            intent.getParcelableExtra(PrintService.EXTRA_PRINT_JOB_INFO, PrintJobInfo::class.java)
        } else {
            @Suppress("DEPRECATION")
            intent.getParcelableExtra(PrintService.EXTRA_PRINT_JOB_INFO)
        }
        val initialSafe = if (jobInfo?.hasAdvancedOption(OPT_SAFE_MARGIN) == true) {
            jobInfo.getAdvancedIntOption(OPT_SAFE_MARGIN) != 0
        } else {
            prefs.getSafeBottomMargin(true)
        }
        val initialQuiet = prefs.getQuietMode()

        setContent {
            PrintMeTheme {
                var safeMargin by rememberSaveable { mutableStateOf(initialSafe) }
                var quietMode by rememberSaveable { mutableStateOf(initialQuiet) }

                val cancel = {
                    setResult(Activity.RESULT_CANCELED)
                    finish()
                }

                Scaffold(
                    topBar = {
                        TopAppBar(
                            navigationIcon = {
                                IconButton(
                                    onClick = cancel,
                                ) {
                                    Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "กลับ")
                                }
                            },
                            title = {
                                Text("ตัวเลือกพิมพ์", modifier = Modifier.semantics { heading() })
                            },
                        )
                    },
                    bottomBar = {
                        Surface(tonalElevation = 3.dp) {
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .navigationBarsPadding()
                                    .padding(16.dp),
                                horizontalArrangement = Arrangement.spacedBy(12.dp),
                            ) {
                                OutlinedButton(
                                    onClick = cancel,
                                    modifier = Modifier
                                        .weight(1f)
                                        .heightIn(min = 52.dp),
                                ) {
                                    Text("ยกเลิก")
                                }
                                Button(
                                    onClick = {
                                        prefs.setSafeBottomMargin(safeMargin)
                                        prefs.setQuietMode(quietMode)
                                        val data = Intent().apply {
                                            if (jobInfo != null) {
                                                val updated = PrintJobInfo.Builder(jobInfo)
                                                updated.putAdvancedOption(OPT_SAFE_MARGIN, if (safeMargin) 1 else 0)
                                                putExtra(PrintService.EXTRA_PRINT_JOB_INFO, updated.build())
                                            }
                                        }
                                        setResult(Activity.RESULT_OK, data)
                                        finish()
                                    },
                                    modifier = Modifier
                                        .weight(1f)
                                        .heightIn(min = 52.dp),
                                ) {
                                    Text("ใช้ตัวเลือก")
                                }
                            }
                        }
                    },
                ) { innerPadding ->
                    Box(
                        modifier = Modifier.fillMaxSize().padding(innerPadding),
                        contentAlignment = Alignment.TopCenter,
                    ) {
                        Column(
                            modifier = Modifier
                                .widthIn(max = 640.dp)
                                .fillMaxWidth()
                                .verticalScroll(rememberScrollState())
                                .padding(16.dp),
                            verticalArrangement = Arrangement.spacedBy(12.dp),
                        ) {
                            Text(
                                "ใช้ตัวเลือกด้านล่างแล้วกลับไปตรวจสอบงานในหน้าพิมพ์ของ Android",
                                style = MaterialTheme.typography.bodyMedium,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                            ElevatedCard(modifier = Modifier.fillMaxWidth()) {
                                Column(
                                    modifier = Modifier.padding(16.dp),
                                    verticalArrangement = Arrangement.spacedBy(8.dp),
                                ) {
                                    SettingsToggleRow(
                                        title = "เว้นขอบล่าง 20 มม.",
                                        description = "ช่วยให้ข้อความท้ายหน้าพิมพ์ได้ครบใน Canon G2000/G2010",
                                        checked = safeMargin,
                                        onCheckedChange = { safeMargin = it },
                                    )
                                    HorizontalDivider()
                                    SettingsToggleRow(
                                        title = "พิมพ์เงียบ",
                                        description = "ลดเสียงกลไกในเครื่องพิมพ์ที่รองรับ",
                                        checked = quietMode,
                                        onCheckedChange = { quietMode = it },
                                    )
                                }
                            }
                        }
                    }
                }
            }
        }
    }

    companion object {
        const val OPT_SAFE_MARGIN = "printme_safe_margin"
    }
}
