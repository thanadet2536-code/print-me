# PrintMe (`print-me`)

แอปสั่งพิมพ์ Android แบบ Open-Source, ไร้โฆษณา, ไร้การติดตาม, พัฒนาด้วย Kotlin + Jetpack Compose สำหรับเครื่องพิมพ์ Canon PIXMA ที่ต่อผ่านสาย **USB OTG** โดยเฉพาะ (เน้น **MP287**, **G2000**, **G2010** และรุ่นใกล้เคียง)

> **ข้อจำกัดความรับผิดชอบ (Disclaimer):** โปรเจกต์อิสระแบบ Clean-Room (GPL-3.0-or-later) ไม่มีความเกี่ยวข้องหรือได้รับการรับรองจาก Canon Inc. หรือ NokoPrint LLC ชื่อทางการค้าทั้งหมดเป็นทรัพย์สินของเจ้าของสิทธิ์นั้นๆ

---

## เครื่องพิมพ์ที่รองรับและขอบเขตใน `v0.2.2` (USB OTG)

ใช้โปรโตคอล **IVEC XML + Canon BJRaster3 (`ESC (` + PackBits)** ที่ตรวจสอบรูปแบบไบต์จาก Gutenprint 5.3.4 และโปรโตคอลบำรุงรักษา 2 ยุค (`IVEC XML` + `Canon BJL`):

| รุ่น / ตระกูล | USB VID:PID | หมายเหตุ |
|---|---|---|
| **Canon PIXMA MP287 / MP280** | `04A9:1746` | 13-slot CMYK, `SetSilent=ON/OFF`, `ESC (P` 6 ไบต์, `ESC (T`, 300/600 DPI สี & ขาวดำ, บำรุงรักษาแบบ `BJL_CLASSIC` |
| **Canon PIXMA G2000 / G2010** *(รวม G1000 / G1010 / G3010 / G4000)* | `04A9:1795`, `183A`, `1796`, `1839`, `181D` | 7-slot KCMY, `ESC (P` 9 ไบต์ (`0xff`), `ESC (v`, **Safe Bottom Margin** เว้นขอบล่าง 20 มม., `G2010/G1010/G3010` ใช้ `IVEC_XML`, `G2000/G1000` ใช้ `BJL_CLASSIC` |
| **รุ่นพี่น้อง BJRaster3** | หลายรุ่น | `iP2700 / iP2770`, `MP250 / MP258`, `MP230 / MP237`, `MP495`, `MG2400 / MG2500 / MG2570S`, `MG2900 / MG3000 / E460 / E470`, `E3100 / TS3100` |
| **Canon รุ่นใหม่ `NCCe`-only (`G2020`, `G3020`, `TS3400` ฯลฯ)** | — | **ถูกบล็อกชั่วคราวใน `v0.2.2`** ทั้งการพิมพ์และการบำรุงรักษา เพื่อป้องกันการส่งคำสั่ง BJRaster3 / IVEC รุ่นเก่าที่ไม่เข้ากัน (รอ PWG-over-IVEC ใน Phase 3 หลังเก็บ wire capture จากเครื่องจริง) |

---

## ฟีเจอร์หลัก (Phase 1, Phase 2, Audit Hardening & UX/UI Redesign — `v0.2.2`)

### 1. การพิมพ์เอกสาร & ระบบจัดการหน้ากระดาษ
- **Dual Entry-Point:**
  - หน้าหลัก **4-Tile Home Screen** เข้าถึงไฟล์ **PDF**, **รูปภาพ**, **ถ่ายเอกสารบัตรประชาชน**, และ **พิมพ์หน้าทดสอบ (Test Page)** พร้อมแถบวัดขอบล่าง 5–25 มม.
  - รับ **Share / Open With** (`ACTION_SEND`, `ACTION_VIEW`, และ `ACTION_SEND_MULTIPLE` สำหรับแชร์ภาพหน้า-หลังบัตรประชาชน) จาก LINE, Gallery, Files, Chrome
  - ลงทะเบียนเป็น **Android System `PrintService`** (เปิดที่ *ตั้งค่า > การพิมพ์* เพื่อสั่งพิมพ์จากทุกแอปในเครื่อง)
- **ID Card Copy (ถ่ายเอกสารบัตรประชาชน หน้า-หลัง ลง A4):** จัดวางขนาดมาตรฐาน `85.6 × 54 มม.` (เลือก `100%` หรือ `120% ขยายอ่านง่าย`) พร้อมมุมตัด (crop marks) และ **โหมดถ่ายเอกสารขาวดำคมชัด**
- **2-Up Page Layout (`TWO_UP`):** พิมพ์เอกสาร PDF 2 หน้าต่อกระดาษ 1 แผ่นเพื่อประหยัดกระดาษ
- **Quiet Mode (`SetSilent`):** ลดเสียงกลไกและป้อนกระดาษเบาลง ทั้งแบบต่อชิ้นงานใน Preview (BJRaster3) และสั่งเปิด/ปิดถาวรบนเครื่องพิมพ์รุ่น `BJL_CLASSIC`
- **Full-Screen Print Preview & Consolidated Settings (`PreviewScreen` + `PrintJobCalculator`):** เลือกขนาดกระดาษ (`A4`, `Letter`, `4×6"`), คุณภาพ (`300 DPI` / `600 DPI`), สี/ขาวดำ, จำนวนชุด, ช่วงหน้า (`1-3, 5`), Fit/Fill, หมุน 90°, และ **Safe Bottom Margin** ใน `ModalBottomSheet` เดียว พร้อมแถบสรุป 1 บรรทัด, ตรวจความถูกต้องของ `pageRange`, และคำนวณจำนวนหน้า/จำนวนแผ่นกระดาษจริงบนปุ่มพิมพ์
- **ประหยัดแรม (Banded Streaming):** เรนเดอร์ทีละแถบ 256 บรรทัด ป้องกัน OOM แม้พิมพ์ 600 DPI หลายหน้า

### 2. พิมพ์ปิดจอ & คิวงานเบื้องหลัง (Screen-Off Printing + Persisted Queue)
- **`PARTIAL_WAKE_LOCK` + `UsbSessionLock` + `PrinterTargetIdentity`:** ต่ออายุ WakeLock (`30` นาที) ต่อชิ้นงานและต่อหน้าทั้งใน `PrintJobForegroundService` และ `PrintMeService`, ล็อก USB session ป้องกัน probe ขัดจังหวะ, และจับคู่เครื่องพิมพ์ด้วย `resolveTargetDevice` (VID/PID + Serial/DeviceName ไม่ตกไปพิมพ์ข้ามรุ่น) พร้อม `UsbPrinterMonitor.requestRefresh()` แบบ single-thread IO
- **Atomic `SpoolManager` (`noBackupFilesDir/spool/`):** คัดลอก `content://` ลงพื้นที่ `noBackupFilesDir/spool` บน `Dispatchers.IO` ผ่าน `spoolSourceStrict` (ตรวจพื้นที่ว่าง >= 16 MB, ล้มเหลวแล้วโยน `SpoolException` ทันที ไม่ fallback กลับไปใช้ URI ชั่วคราว) และเก็บกวาดไฟล์ค้าง/โฟลเดอร์เก่า `cacheDir/spool` ตอนเปิดแอป
- **Persisted FIFO Queue & Per-Job Cancel:** บันทึกคิวลง `noBackupFilesDir/print_queue.json` แบบ atomic write (`QueuePersistence`), ใช้ `START_REDELIVER_INTENT` / `START_NOT_STICKY` + `stopSelfResult`, และแยก `jobCancelFlags` รายงานพร้อมปุ่มยกเลิกรายงาน/ล้างคิวและช่องแจ้งเตือนแยก (`printme_alerts`)
- **Non-Invasive Sync & Stall Deadline:** ใช้ `prepareForPrintJob` + `awaitPrinterIdleAfterJob` แทนการส่ง `softReset()` สุ่มสี่สุ่มห้า และกำหนด stall deadline **90 วินาที** (หรือ **5 นาที** เมื่อรอเติมกระดาษ/ปิดฝา) พร้อมตัดงานทันทีเมื่อเครื่องรายงานข้อผิดพลาดร้ายแรงหรือถอดสาย USB
- **Battery Optimization Guidance:** ประกาศ `REQUEST_IGNORE_BATTERY_OPTIMIZATIONS`, ตรวจ `isIgnoringBatteryOptimizations`, และแสดงปุ่มตั้งค่าแบตเบื้องหลังแบบไม่จำกัด

### 3. ศูนย์บำรุงรักษาเครื่องพิมพ์ 2 โปรโตคอล & ความปลอดภัยหัวพิมพ์
- **รองรับทั้ง `IVEC_XML` (`cmdtocanonij3`) และ `BJL_CLASSIC` (`cmdtocanonij2`):** เลือกอัตโนมัติตามรุ่น/PID (กันรุ่น `NCCe` อย่าง `G2020`/`G3020`/`TS3400` ออกจากการจับคู่เป็น `IVEC_XML`) หรือเลือก manual override
- **แยกสิทธิ์คำสั่งตามความสามารถจริงของโปรโตคอล:**
  - `IVEC_XML` (`cmdtocanonij3`): รองรับ **อ่านสถานะ (`STATUS_REFRESH`)**, **Nozzle Check**, **Regular Cleaning**, และ **Deep Cleaning**; ส่วน **Roller Clean**, **Bottom Plate Clean**, และ **Quiet Mode ON/OFF** ถูกบล็อกอย่างชัดเจนบน `IVEC_XML` (ทั้งใน `CanonMaintenance.buildPayload` และ UI) พร้อมแนะนำกดปุ่มหน้าเครื่อง (**เลข 6** / **เลข 7** / เมนูเครื่อง)
  - `BJL_CLASSIC` (`cmdtocanonij2`): รองรับครบทั้ง Nozzle Check, Regular/Deep Cleaning (`ALL`/`BLACK`/`COLOR`), Roller Clean, Bottom Plate Clean, และ Quiet Mode ON/OFF
- **Hard 10-Minute Deep Clean Cooldown + Verification Tracking:** บันทึกเวลาทันทีที่ส่งคำสั่งลง USB (`markDeepCleanDispatched`) แยกตาม `deviceKey`, บล็อกทั้งใน `PrintJobForegroundService` และ `MaintenanceScreen` (ล็อกปุ่ม + dialog พร้อมนับถอยหลัง `MM:SS`), เตือนเมื่อล้างเกิน 2 ครั้งใน 24 ชม., และแสดงสถานะการยืนยันในประวัติ (`ยืนยันจากเครื่อง` vs `ส่งคำสั่งแล้ว (รุ่นนี้ไม่ยืนยันกลับ)`)
- **Live Telemetry & Physical Guide:** แปล `CIR:` / `CTK:` และ Support Code (`1000`, `1200`, `1300`, `1401`, `1403`, `1485`, `1686`, `1687`, `1688`, `1700`, `1701`, `5100`, `5B00`, `5B01`, `B200`) พร้อมคู่มือหน้าเครื่องครบ **เลข 1–11** (G2010/LCD), **นับไฟ 1–8** (G2000), และ **A/H/Y/U/L** (MP287)

### 4. GitHub Releases Self-Update Hardening (ตั้งแต่ `v0.2.1` — Active ใน `v0.2.2`)
- เลือกเฉพาะ release asset ที่ตรงรูปแบบ `print-me-vX.Y.Z...-github.apk` (ปฏิเสธ `-debug`, `-unsigned`, `-offline` และต้องพบเพียง 1 ไฟล์เท่านั้น)
- **บังคับตรวจ SHA-256 (`<apkName>.sha256` / `SHA256SUMS.txt`)** และลิงก์ HTTPS ทุกขั้นตอน (ไม่มี checksum = ยกเลิกการติดตั้ง)
- **Pre-Install `PackageInfo` Verification:** ตรวจ `packageName` ตรงกัน, `versionCode > installed` (กัน downgrade), และ **signing certificate SHA-256 digest** ตรงกับแอปที่ติดตั้งอยู่ก่อนส่งให้ Android PackageInstaller
- ปิดกั้นการเรียกตรวจสอบอัปเดตทั้งแบบอัตโนมัติและกดมือด้วย `BuildConfig.SELF_UPDATE_ENABLED && AppUpdater.isSupported`

### 5. การออกแบบ UX/UI ใหม่ & การยกระดับการใช้งาน (`v0.2.2`)
- **Fixed Brand Theme & Thai Readability (`PrintMeTheme`):** ใช้สีหลักแบรนด์ `#0B4F8C` แบบตายตัว (ปิด Material You Dynamic Color เพื่อกันสีวอลเปเปอร์กลืนความคอนทราสต์ของป้ายสถานะ), ปรับขนาดฟอนต์ภาษาไทยอ่านสบาย (`>= 16sp` สำหรับข้อความหลัก), และมุมโค้ง `16dp`
- **4-Tile Home Screen, Top Printer/Ink Card & Quick Probe:** การ์ดด้านบนแสดงเครื่องพิมพ์ที่ใช้งานพร้อม `InkLevelBars` และปุ่มสลับเครื่อง (`PrinterSelectorScreen`), ขับเคลื่อนการอ่านสถานะแบบ non-invasive ด้วย `IvecCommands.GET_STATUS` ที่ล็อกผ่าน `UsbSessionLock` เพื่อไม่แทรกแซงงานที่กำลังพิมพ์
- **`PrinterSelectorScreen` (USB OTG + Phase 3 Wi-Fi Placeholder):** เลือกเครื่องพิมพ์ที่ต่อผ่านสาย USB OTG (จำ `selectedPrinterKey` ข้ามครั้ง) พร้อมช่องเตรียมพร้อมสำหรับ Wi-Fi ใน Phase 3 โดย **ไม่เพิ่มสิทธิ์เครือข่ายใดๆ** ในแอปหลัก (รักษา `offline` flavor ให้ไร้สิทธิ์เน็ต 100%)
- **Full-Screen `PreviewScreen` + `ModalBottomSheet` + `PrintJobCalculator`:** แสดงพรีวิวเอกสารเต็มหน้าพร้อมแถบสรุปตั้งค่า 1 บรรทัด, รวมการตั้งค่าทั้งหมดไว้ใน `ModalBottomSheet` เดียว, ตรวจสอบความถูกต้องของ `pageRange` แบบ real-time, และคำนวณจำนวนหน้า/จำนวนแผ่นกระดาษจริงผ่าน `PrintJobCalculator`
- **Visual `InkLevelBars` (`CIR` `%` + `CTK` Status Tokens):** แสดงกราฟแท่งระดับหมึกแยกสี (`C`/`M`/`Y`/`K`) จากทั้งค่าเปอร์เซ็นต์ `CIR` (`0–100%`) และสถานะ token จาก `CTK`/`CIR` (`ปกติ`, `ใกล้หมด`, `หมด`, `ไม่ทราบระดับ (UK)`, `ไม่พบตลับ`)
- **Persisted Print Preferences:** จดจำค่า `scaleMode`, `layoutMode`, `safeBottomMargin` **แยกตามเครื่องพิมพ์ (`deviceKey`)**, และ `selectedPrinterKey` ใน `PrintMePreferences`

---

## สิ่งที่ยังต้องทดสอบบนเครื่องพิมพ์และมือถือจริง

1. **Golden USB Wire Captures (`usbmon` / Wireshark):** เทียบ byte stream จริงจาก Canon driver กับ BJRaster3 / `IVEC_XML` / `BJL_CLASSIC` บน **MP287**, **G2000**, และ **G2010**
2. **BJL `GET_STATUS` Response Behavior:** ทดสอบว่าเครื่องรุ่นเก่า (`MP287`, `G2000`) ตอบกลับทาง Bulk-IN หรือไม่ (`verified = false`) รวมถึงพฤติกรรมของ `awaitPrinterIdleAfterJob`
3. **USB OTG VBUS Power Drop:** ทดสอบพิมพ์เอกสารหลายสิบหน้าแบบปิดหน้าจอและ Deep Clean 150 วินาทีบนมือถือจริง (โดยเฉพาะสาย OTG ไม่มีไฟเลี้ยงแยก)
4. **OEM Background Killers & Android 14/15/16 FGS Limits:** ทดสอบบน MIUI/HyperOS, ColorOS, FuntouchOS, OneUI เพื่อยืนยันว่าคิวไม่ถูก OS สังหารกลางงาน
5. **Physical Button & LCD/Blink Guide Confirmation:** ตรวจเช็กความตรงของเมนูหน้าเครื่องจริง (`เลข 1–11`, `กระพริบ 1–8`, `A/H/Y/U/L`)

---

## แผนพัฒนา Phase 3 (เรียงตามลำดับความสำคัญ)

1. **Wi-Fi IPP Everywhere + AirPrint + eSCL:** พิมพ์และสแกนผ่าน Wi-Fi โดยตรง (mDNS + IPP PDF/PWG + eSCL)
2. **PWG-over-IVEC สำหรับเครื่อง Canon `NCCe` (`G2020` / `G3020` / `TS3400`):** พัฒนาและปลดล็อกหลังเก็บ wire capture (`CNCL_GetSendDataPWGRasterCommand`) บนเครื่องจริง
3. **Flatbed USB Scanning (`pixma` protocol `0xdb20`..`0xd420`):** สแกนเอกสารจากเครื่อง All-in-One ผ่าน USB เส้นเดียวกัน

> อ่านรายละเอียดสถาปัตยกรรมเชิงลึก การตรวจสอบช่องโหว่ และ Audit Checklist ฉบับเต็มได้ที่ [docs/PHASE2_ARCHITECTURE_AND_AUDIT.md](docs/PHASE2_ARCHITECTURE_AND_AUDIT.md)

---

## มี APK 2 รุ่นให้เลือกใช้ (Self-Update vs 100% Offline)

1. **`print-me-...-github.apk` (`github` flavor):**
   - มีปุ่ม **เช็กและอัปเดตเวอร์ชันใหม่จาก GitHub** ในตัวแอป (ตรวจ asset rule, SHA-256, `PackageInfo` signing cert และ `versionCode` ก่อนติดตั้ง)
   - ขอสิทธิ์เฉพาะ `INTERNET` และ `REQUEST_INSTALL_PACKAGES` เพิ่มเติม (ใน `app/src/github/AndroidManifest.xml`)
2. **`print-me-...-offline.apk` (`offline` flavor):**
   - **ไม่มีสิทธิ์ `INTERNET` และ `REQUEST_INSTALL_PACKAGES` เลย (100% Offline)** และตรวจซ้ำทั้ง debug + release ใน CI ด้วย `aapt2 dump permissions`
   - ใช้ **[Obtainium](https://github.com/ImranR98/Obtainium)** เพิ่มลิงก์ GitHub Repo เพื่อรับอัปเดตได้โดยแอปหลักไม่ต้องขอสิทธิ์เน็ต

### วิธีตั้งค่า Release Signing Keystore บน GitHub Actions (สำคัญสำหรับการกดอัปเดตทับ)
Android อนุญาตให้ติดตั้ง APK เวอร์ชันใหม่อัปเดตทับตัวเดิมได้ **เฉพาะเมื่อเซ็นด้วย Keystore เดียวกันเท่านั้น** (และ `release.yml` จะ fail-closed หากไม่มี secret เหล่านี้ เว้นแต่รัน `workflow_dispatch` พร้อมเปิด `allow_debug_test_build = true` สำหรับ pre-release ทดสอบ):
1. สร้าง Keystore 1 ครั้งบนเครื่องของคุณ (เก็บไฟล์ไว้เป็นความลับ ห้าม commit ลง git):
   ```bash
   keytool -genkeypair -v -keystore printme-release.jks -alias printme -keyalg RSA -keysize 2048 -validity 10000
   ```
2. ใส่ใน GitHub Repository **Settings → Secrets and variables → Actions**:
   - `KEYSTORE_BASE64`, `KEYSTORE_PASSWORD`, `KEY_ALIAS` (`printme`), `KEY_PASSWORD`
3. เมื่อแก้โค้ดเพิ่มฟีเจอร์แล้ว ให้ปรับ `versionCode` / `versionName` ใน `app/build.gradle.kts` ให้ตรงกับ tag จากนั้น `git tag v0.2.2 && git push --tags` — `.github/workflows/release.yml` จะตรวจสอบ tag เทียบ `versionName`, รัน tests, บิลด์, เซ็น, ตรวจ `aapt2` offline APK, และอัปโหลด APK + `.sha256` + `SHA256SUMS.txt` ขึ้น GitHub Releases

---

## การทดสอบและบิลด์ (Build & Verification)

```bash
# รัน JVM unit tests, Android unit tests (ทั้ง 2 flavor), Lint, และบิลด์ Debug + Release APKs
./gradlew :core:canon-bjl:test :app:testOfflineDebugUnitTest :app:testGithubDebugUnitTest :app:lintOfflineDebug :app:assembleOfflineDebug :app:assembleGithubDebug :app:assembleOfflineRelease :app:assembleGithubRelease
```

