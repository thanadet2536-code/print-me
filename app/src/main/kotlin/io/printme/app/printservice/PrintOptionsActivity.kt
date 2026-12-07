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
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material3.Button
import androidx.compose.material3.ElevatedCard
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import io.printme.app.prefs.PrintMePreferences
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
                var safeMargin by remember { mutableStateOf(initialSafe) }
                var quietMode by remember { mutableStateOf(initialQuiet) }

                Scaffold(
                    topBar = {
                        TopAppBar(
                            navigationIcon = {
                                IconButton(
                                    onClick = {
                                        setResult(Activity.RESULT_CANCELED)
                                        finish()
                                    },
                                ) {
                                    Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "กลับ")
                                }
                            },
                            title = {
                                Text("ตัวเลือกเพิ่มเติม PrintMe", fontWeight = FontWeight.Bold)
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
                                    onClick = {
                                        setResult(Activity.RESULT_CANCELED)
                                        finish()
                                    },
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
                                                putExtra(PrintService.EXTRA_PRINT_JOB_INFO, jobInfo)
                                            }
                                        }
                                        setResult(Activity.RESULT_OK, data)
                                        finish()
                                    },
                                    modifier = Modifier
                                        .weight(1f)
                                        .heightIn(min = 52.dp),
                                ) {
                                    Text("บันทึก")
                                }
                            }
                        }
                    },
                ) { innerPadding ->
                    Column(
                        modifier = Modifier
                            .fillMaxSize()
                            .padding(innerPadding)
                            .padding(16.dp),
                        verticalArrangement = Arrangement.spacedBy(14.dp),
                    ) {
                        ElevatedCard(modifier = Modifier.fillMaxWidth()) {
                            Column(
                                modifier = Modifier.padding(16.dp),
                                verticalArrangement = Arrangement.spacedBy(16.dp),
                            ) {
                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.SpaceBetween,
                                ) {
                                    Column(
                                        modifier = Modifier
                                            .weight(1f)
                                            .padding(end = 12.dp),
                                    ) {
                                        Text(
                                            "กันขอบล่างตกขอบ (รุ่น G2000/G2010)",
                                            style = MaterialTheme.typography.titleSmall,
                                            fontWeight = FontWeight.SemiBold,
                                        )
                                        Text(
                                            "เว้นระยะปลอดภัย 20 มม. ด้านล่างเพื่อไม่ให้ข้อความท้ายหน้าถูกตัด",
                                            style = MaterialTheme.typography.bodySmall,
                                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                                        )
                                    }
                                    Switch(
                                        checked = safeMargin,
                                        onCheckedChange = { safeMargin = it },
                                    )
                                }

                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.SpaceBetween,
                                ) {
                                    Column(
                                        modifier = Modifier
                                            .weight(1f)
                                            .padding(end = 12.dp),
                                    ) {
                                        Text(
                                            "โหมดพิมพ์เงียบ",
                                            style = MaterialTheme.typography.titleSmall,
                                            fontWeight = FontWeight.SemiBold,
                                        )
                                        Text(
                                            "ลดเสียงกลไกและการป้อนกระดาษระหว่างพิมพ์ เหมาะกับตอนกลางคืน",
                                            style = MaterialTheme.typography.bodySmall,
                                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                                        )
                                    }
                                    Switch(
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
