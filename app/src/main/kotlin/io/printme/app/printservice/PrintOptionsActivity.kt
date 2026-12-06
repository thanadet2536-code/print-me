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
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Button
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import io.printme.app.prefs.PrintMePreferences
import io.printme.app.ui.theme.PrintMeTheme

/**
 * Advanced Print Options screen opened when the user taps "More options" inside Android's
 * system print dialog.
 */
class PrintOptionsActivity : ComponentActivity() {

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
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

        setContent {
            PrintMeTheme {
                var safeMargin by remember { mutableStateOf(initialSafe) }
                Scaffold { innerPadding ->
                    Column(
                        modifier = Modifier
                            .fillMaxSize()
                            .padding(innerPadding)
                            .padding(20.dp),
                        verticalArrangement = Arrangement.spacedBy(16.dp),
                    ) {
                        Text(
                            text = "ตัวเลือกเพิ่มเติม PrintMe",
                            style = MaterialTheme.typography.headlineSmall,
                        )
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.SpaceBetween,
                        ) {
                            Column(modifier = Modifier.weight(1f).padding(end = 12.dp)) {
                                Text("ขอบล่างปลอดภัย (Safe Bottom Margin)", style = MaterialTheme.typography.titleMedium)
                                Text(
                                    "เว้นขอบล่าง 20 มม. เพื่อป้องกันขอบล่างขาดบน Canon G2000 / G2010 / G1010",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                )
                            }
                            Switch(checked = safeMargin, onCheckedChange = { safeMargin = it })
                        }
                        Spacer(Modifier.height(12.dp))
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(12.dp),
                        ) {
                            OutlinedButton(
                                onClick = {
                                    setResult(Activity.RESULT_CANCELED)
                                    finish()
                                },
                                modifier = Modifier.weight(1f),
                            ) {
                                Text("ยกเลิก")
                            }
                            Button(
                                onClick = {
                                    prefs.setSafeBottomMargin(safeMargin)
                                    val updated = if (jobInfo != null && Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                                        // Return standard extra bundle option when supported
                                        jobInfo
                                    } else {
                                        jobInfo
                                    }
                                    val data = Intent().apply {
                                        if (updated != null) {
                                            putExtra(PrintService.EXTRA_PRINT_JOB_INFO, updated)
                                        }
                                    }
                                    setResult(Activity.RESULT_OK, data)
                                    finish()
                                },
                                modifier = Modifier.weight(1f),
                            ) {
                                Text("บันทึก")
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
