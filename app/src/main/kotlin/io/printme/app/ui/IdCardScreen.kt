// SPDX-License-Identifier: GPL-3.0-or-later
package io.printme.app.ui

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Matrix
import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Badge
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Image
import androidx.compose.material.icons.filled.Info
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.ElevatedCard
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.exifinterface.media.ExifInterface
import io.printme.app.render.DocumentPrintPipeline
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
@Composable
fun IdCardScreen(
    frontUri: Uri?,
    backUri: Uri?,
    onFrontUriChange: (Uri?) -> Unit,
    onBackUriChange: (Uri?) -> Unit,
    onOpenPreview: (frontUri: Uri, backUri: Uri?, scalePercent: Int, highContrastMono: Boolean) -> Unit,
    onBack: () -> Unit,
) {
    val context = LocalContext.current
    var scalePercent by remember { mutableIntStateOf(100) }
    var highContrastMono by remember { mutableStateOf(false) }

    val frontPicker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null) onFrontUriChange(uri)
    }
    val backPicker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null) onBackUriChange(uri)
    }

    Scaffold(
        topBar = {
            TopAppBar(
                navigationIcon = {
                    IconButton(onClick = onBack) {
                        Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "กลับ")
                    }
                },
                title = {
                    Column {
                        Text("ถ่ายเอกสารบัตรประชาชน", fontWeight = FontWeight.Bold)
                        Text(
                            "จัดหน้าบัตร หน้า-หลัง ลงกระดาษ A4 แผ่นเดียว",
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                },
            )
        },
        bottomBar = {
            Surface(tonalElevation = 3.dp) {
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .navigationBarsPadding()
                        .padding(16.dp),
                ) {
                    Button(
                        onClick = {
                            frontUri?.let { f ->
                                onOpenPreview(f, backUri, scalePercent, highContrastMono)
                            }
                        },
                        enabled = frontUri != null,
                        modifier = Modifier
                            .fillMaxWidth()
                            .heightIn(min = 54.dp),
                    ) {
                        Icon(Icons.Default.Badge, contentDescription = null)
                        Spacer(Modifier.width(8.dp))
                        Text("จัดหน้าและดูตัวอย่างก่อนพิมพ์ (A4)")
                    }
                }
            }
        },
    ) { innerPadding ->
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(innerPadding)
                .verticalScroll(rememberScrollState())
                .padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp),
        ) {
            Card(
                colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.primaryContainer),
                modifier = Modifier.fillMaxWidth(),
            ) {
                Row(
                    modifier = Modifier.padding(12.dp),
                    verticalAlignment = Alignment.Top,
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    Icon(
                        Icons.Default.Info,
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.onPrimaryContainer,
                    )
                    Text(
                        "ระบบจะจัดด้านหน้าไว้ครึ่งบนและด้านหลังไว้ครึ่งล่างของแผ่น A4 ตามสัดส่วนมาตรฐาน พร้อมเส้นมุมตัด (Crop Marks) อัตโนมัติ",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onPrimaryContainer,
                    )
                }
            }

            // Front Image Card
            IdCardSlotCard(
                context = context,
                title = "ด้านหน้าบัตร (จำเป็น)",
                emptyHint = "ยังไม่ได้เลือกรูปด้านหน้าบัตร",
                uri = frontUri,
                buttonLabel = if (frontUri == null) "เลือกรูปด้านหน้าบัตร" else "เปลี่ยนรูปด้านหน้า",
                onPick = { frontPicker.launch(arrayOf("image/*")) },
                onClear = if (frontUri != null) ({ onFrontUriChange(null) }) else null,
            )

            // Back Image Card
            IdCardSlotCard(
                context = context,
                title = "ด้านหลังบัตร (ไม่บังคับ)",
                emptyHint = "เว้นว่างได้หากต้องการพิมพ์เฉพาะด้านหน้า",
                uri = backUri,
                buttonLabel = if (backUri == null) "เลือกรูปด้านหลังบัตร" else "เปลี่ยนรูปด้านหลัง",
                onPick = { backPicker.launch(arrayOf("image/*")) },
                onClear = if (backUri != null) ({ onBackUriChange(null) }) else null,
            )

            // Scale Selection
            Text("ขนาดบัตรบนกระดาษ", style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.SemiBold)
            FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                FilterChip(
                    selected = scalePercent == 100,
                    onClick = { scalePercent = 100 },
                    label = { Text("100% ขนาดบัตรจริง 85.6 × 54 มม.") },
                )
                FilterChip(
                    selected = scalePercent == 120,
                    onClick = { scalePercent = 120 },
                    label = { Text("120% ขยายอ่านง่าย") },
                )
            }

            // High-Contrast Mono Toggle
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
                        "โหมดถ่ายเอกสารขาวดำคมชัด",
                        style = MaterialTheme.typography.titleSmall,
                        fontWeight = FontWeight.SemiBold,
                    )
                    Text(
                        "แปลงเป็นภาพขาวดำและเพิ่มความคมชัดตัวอักษร ลดพื้นหลังเทาของภาพถ่ายจากมือถือ",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
                Switch(
                    checked = highContrastMono,
                    onCheckedChange = { highContrastMono = it },
                )
            }
        }
    }
}

@Composable
private fun IdCardSlotCard(
    context: Context,
    title: String,
    emptyHint: String,
    uri: Uri?,
    buttonLabel: String,
    onPick: () -> Unit,
    onClear: (() -> Unit)?,
) {
    var displayName by remember(uri) { mutableStateOf("") }
    var thumb by remember(uri) { mutableStateOf<Bitmap?>(null) }

    LaunchedEffect(uri) {
        if (uri == null) {
            displayName = ""
            thumb = null
        } else {
            val loaded = withContext(Dispatchers.IO) {
                val name = DocumentPrintPipeline.queryDisplayName(context, uri, "card.jpg")
                val bmp = decodeCardThumbnail(context, uri, maxDim = 640)
                name to bmp
            }
            displayName = loaded.first
            thumb = loaded.second
        }
    }

    ElevatedCard(modifier = Modifier.fillMaxWidth()) {
        Column(
            modifier = Modifier.padding(14.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(title, style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.SemiBold)
                if (onClear != null) {
                    IconButton(onClick = onClear) {
                        Icon(Icons.Default.Close, contentDescription = "ล้างรูปที่เลือก")
                    }
                }
            }

            if (uri != null) {
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(150.dp)
                        .clip(RoundedCornerShape(8.dp))
                        .background(Color(0xFFE9EDF2))
                        .border(1.dp, MaterialTheme.colorScheme.outlineVariant, RoundedCornerShape(8.dp)),
                    contentAlignment = Alignment.Center,
                ) {
                    val bmp = thumb
                    if (bmp != null) {
                        Image(
                            bitmap = bmp.asImageBitmap(),
                            contentDescription = title,
                            contentScale = ContentScale.Fit,
                            modifier = Modifier.fillMaxSize(),
                        )
                    } else {
                        Icon(Icons.Default.Image, contentDescription = null, tint = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                }
                Text(
                    displayName.ifBlank { uri.lastPathSegment ?: "รูปภาพที่เลือก" },
                    style = MaterialTheme.typography.bodySmall,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            } else {
                Text(
                    emptyHint,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }

            OutlinedButton(
                onClick = onPick,
                modifier = Modifier.fillMaxWidth(),
            ) {
                Icon(Icons.Default.Image, contentDescription = null)
                Spacer(Modifier.width(8.dp))
                Text(buttonLabel)
            }
        }
    }
}

private fun decodeCardThumbnail(context: Context, uri: Uri, maxDim: Int): Bitmap? {
    return try {
        val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        context.contentResolver.openInputStream(uri)?.use {
            BitmapFactory.decodeStream(it, null, bounds)
        } ?: return null

        var sample = 1
        while (bounds.outWidth / sample > maxDim * 2 || bounds.outHeight / sample > maxDim * 2) {
            sample *= 2
        }
        val opts = BitmapFactory.Options().apply { inSampleSize = sample }
        val raw = context.contentResolver.openInputStream(uri)?.use {
            BitmapFactory.decodeStream(it, null, opts)
        } ?: return null

        val orientation = try {
            context.contentResolver.openInputStream(uri)?.use {
                ExifInterface(it).getAttributeInt(
                    ExifInterface.TAG_ORIENTATION,
                    ExifInterface.ORIENTATION_NORMAL,
                )
            } ?: ExifInterface.ORIENTATION_NORMAL
        } catch (_: Exception) {
            ExifInterface.ORIENTATION_NORMAL
        }

        val m = Matrix()
        when (orientation) {
            ExifInterface.ORIENTATION_ROTATE_90 -> m.postRotate(90f)
            ExifInterface.ORIENTATION_ROTATE_180 -> m.postRotate(180f)
            ExifInterface.ORIENTATION_ROTATE_270 -> m.postRotate(270f)
            ExifInterface.ORIENTATION_FLIP_HORIZONTAL -> m.postScale(-1f, 1f)
            ExifInterface.ORIENTATION_FLIP_VERTICAL -> m.postScale(1f, -1f)
            else -> return raw
        }
        val rotated = Bitmap.createBitmap(raw, 0, 0, raw.width, raw.height, m, true)
        if (rotated !== raw) raw.recycle()
        rotated
    } catch (_: Exception) {
        null
    }
}
