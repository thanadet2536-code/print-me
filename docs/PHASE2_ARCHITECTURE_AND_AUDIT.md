# PrintMe (`print-me`) — Phase 2 Architecture, Audit & Whole-App UX/UI Overhaul (`v0.3.0`)

เอกสารนี้อธิบายสถาปัตยกรรม การออกแบบโปรโตคอล USB และการปรับปรุงด้านความปลอดภัย/ความเสถียร/UX-UI (**Audit Hardening & Whole-App UX/UI Overhaul — `v0.3.0`**) โดยยึดตามพฤติกรรมที่มีจริงในโค้ดเท่านั้น ทั้งในมุมการใช้งานจริงและเพื่อให้ **"เอไอสายรีด" (Ruthless Reviewer AI)** ใช้ตรวจช่องโหว่และวางแผน Phase 3 ได้อย่างตรงจุด

---

## 1. End-to-End GitHub Releases Self-Update (ตั้งแต่ `v0.2.1` — Active ใน `v0.3.0`)

แยก build flavor ชัดเจนตั้งแต่ compile time (`versionCode = 5`, `versionName = "0.3.0"`):

- **`github` flavor (`io.printme.app.github`)**:
  - `SELF_UPDATE_ENABLED = true`, `DEFAULT_GITHUB_REPO = "thanadet2536-code/print-me"`
  - มีสิทธิ์ `INTERNET` และ `REQUEST_INSTALL_PACKAGES` เฉพาะใน `app/src/github/AndroidManifest.xml`
  - **Runtime & Build-Time Gate (`PrintMeViewModel.kt`):** ทั้ง `maybeRunSilentUpdateCheck()` และ `checkForUpdate()` / `downloadAndInstallUpdate()` ตรวจ `BuildConfig.SELF_UPDATE_ENABLED && AppUpdater.isSupported` ก่อนเสมอ
  - **Release Lookup & Fallback (`AppUpdater.kt`):** เช็ก `https://api.github.com/repos/<owner>/<repo>/releases/latest` ก่อน หากได้ `HTTP 404` จะ fallback ไปยัง `/releases?per_page=5` และคัด release แรกที่ไม่ได้เป็น draft และมีไฟล์ `.apk`
  - **Strict `github`-Only Asset Selection:** คัดกรองชื่อ asset ด้วย `GITHUB_APK_ASSET_REGEX` (`^print-me-v[0-9]+\.[0-9]+\.[0-9]+(?:-[0-9A-Za-z.]+)?-github\.apk$`) พร้อมปฏิเสธชื่อที่มี `-debug`, `-unsigned`, หรือ `-offline` — **ต้องพบ asset ที่ตรงเงื่อนไขเพียง 1 ไฟล์เท่านั้น** (หากพบ 0 หรือ >1 ไฟล์จะคืน `UpdateCheckResult.Error` ทันที ไม่ fallback ไปเลือก APK อื่นโดยพลการ) พร้อมบันทึก `apkSizeBytes` และ `publishedAt`
  - **Mandatory SHA-256 Verification:** ทั้ง `checkLatestRelease()` และ `downloadAndInstall()` **บังคับต้องมีไฟล์ `<apkName>.sha256` หรือ `SHA256SUMS.txt` บน HTTPS** หากไม่มี URL หรือดึง checksum ไม่ได้ หรือ SHA-256 ของไฟล์ที่ดาวน์โหลดไม่ตรง จะลบไฟล์ทิ้งและยกเลิกการติดตั้งทันที
  - **Pre-Install `PackageInfo` Verification (`verifyApkArchiveBeforeInstall`):** ก่อนเรียก `Intent.ACTION_VIEW` ให้ตรวจสอบ APK ที่ดาวน์โหลดมาผ่าน `PackageManager.getPackageArchiveInfo`:
    1. `packageName` ต้องตรงกับ `context.packageName`
    2. `archiveVersionCode > installedVersionCode` (ป้องกัน downgrade attack)
    3. ชุด SHA-256 digest ของ **signing certificate** (`GET_SIGNING_CERTIFICATES` บน API 28+, `GET_SIGNATURES` บน API 26–27) ต้องตรงกับแอปที่ติดตั้งอยู่ — หากไม่ตรงจะลบไฟล์ APK ทิ้งและคืน `UpdateInstallResult.Error`
  - **`VersionComparator` Flavor Suffix Stripping:** ลบ suffix `-github`, `-offline`, `-debug` ออกวนซ้ำ (case-insensitive) ก่อนตรวจเครื่องหมาย `-` ของ SemVer pre-release
  - **Fail-Closed CI & Release Gates (`.github/workflows/ci.yml` & `.github/workflows/release.yml`):**
    - `ci.yml` รัน unit tests, lint, และบิลด์ทั้ง **debug และ release** (`:app:assembleOfflineRelease :app:assembleGithubRelease`) พร้อมตรวจ `aapt2 dump permissions` บนทั้ง `app-offline-debug.apk` และ `app-offline-release-unsigned.apk`
    - `release.yml` ตรวจให้ `RELEASE_TAG == "v<versionName>"` ใน `app/build.gradle.kts` เสมอ, **fail-closed** หากไม่มี Release Keystore secrets (`KEYSTORE_BASE64`, `KEYSTORE_PASSWORD`, `KEY_ALIAS`, `KEY_PASSWORD`) เว้นแต่สั่งผ่าน `workflow_dispatch` โดยตั้ง `allow_debug_test_build = true` (ซึ่งจะตั้ง `prerelease: true`), และตรวจ `aapt2` offline permissions ก่อนเผยแพร่ Release
- **`offline` flavor (`io.printme.app`)**:
  - `SELF_UPDATE_ENABLED = false`, `AppUpdater.isSupported = false`, และตรวจสอบใน CI ทั้ง debug + release unsigned APK ว่าไม่มีทั้ง `android.permission.INTERNET` และ `REQUEST_INSTALL_PACKAGES`

---

## 2. Dual-Generation Canon USB Maintenance Engine & NCCe Safety Gate (`v0.2.2`)

### การแยกแยะรุ่น `IVEC_XML`, `BJL_CLASSIC` และ `NCCe`
- **`IVEC_MODEL_REGEX` (แก้ไขแล้วใน `v0.2.1`):** ใช้ `G[1234][01245]10|E31\d\d|TS31\d\d` เพื่อจับเฉพาะรุ่น IVEC/BJRaster3 (`G2010`, `G1010`, `G3010`, `G4010`, `E3100`, `TS3100`) โดย **ไม่เผลอจับ** รุ่น 3rd-gen `NCCe` (`G2020`, `G3020`, `TS3400`) มาเป็น `IVEC_XML`
- **`NCCE_MODEL_REGEX` & `CanonMaintenance.isUnsupportedNcceModel(detected)`:** คืน `true` เมื่อ `(detected.isNewerNcceModel && !detected.supportsBjraster3)` หรือ `modelName` ตรงกับ `G[1234]0[267]0|TS3[34]\d\d|TR4[56]\d\d`
- **Explicit Blocking Across All Layers:** เมื่อ `isUnsupportedNcceModel(detected) == true` แอปจะ **บล็อก** การสั่งพิมพ์และการบำรุงรักษาผ่าน USB ทั้งใน `HomeScreen`, `PreviewScreen`, `MaintenanceScreen`, `PrintMeViewModel`, `PrintJobForegroundService` และ `PrintMeService` เพื่อไม่ให้ส่งไบต์ BJRaster3 หรือ IVEC รุ่นเก่าไปยังเครื่องที่รอ PWG-over-IVEC

| โปรโตคอล | รุ่นเป้าหมาย (ตัวอย่าง) | โครงสร้าง Wire Format (Byte-Exact) |
|---|---|---|
| **`IVEC_XML`** (`cmdtocanonij3`) | Canon ปี 2018+: `G2010`, `G1010`, `G3010`, `G4010`, `E3100`, `TS3100` (`PID 0x183A, 0x1839, 0x183B`) | `StartJob(servicetype="maintenance")` + **NUL padding (`0x00` ยาวเท่า `StartJob` เป๊ะ)** + `<ivec:operation>Cleaning\|TestPrint</ivec:operation>` + `EndJob(servicetype="maintenance")` |
| **`BJL_CLASSIC`** (`cmdtocanonij2`) | Canon รุ่นคลาสสิก: `MP287`, `G2000`, `G1000`, `G3000`, `iP2700`, `MP230`, `MG2400/MG2500`, `MG2900/MG3000/E470` | `START_JOB_V1` + `MODE_SHIFT_V1` + `1B 5B 4B 02 00 00 1F` + `"BJLSTART\n<cmd>\nBJLEND\n"` + `END_JOB_V1` |

### ตารางคำสั่งที่รองรับและการบล็อกคำสั่งไม่รองรับ (`isActionSupported`)
- **`STATUS_REFRESH`:** ส่ง `IvecCommands.GET_STATUS` และอ่านผลกลับจาก USB Bulk-IN endpoint (รองรับทั้งสองโปรโตคอล)
- **`NOZZLE_CHECK`, `CLEAN_REGULAR`, `CLEAN_DEEP`:** รองรับทั้ง `IVEC_XML` (`TestPrint` / `Cleaning` `inkgroup=all|black|color`) และ `BJL_CLASSIC` (`@TestPrint=NozzleCheck` / `@Cleaning=1|2{ALL|BLACK|COLOR}`)
- **`ROLLER_CLEAN`, `BOTTOM_PLATE_CLEAN`, `QUIET_MODE_ON`, `QUIET_MODE_OFF`:**
  - รองรับบน **`BJL_CLASSIC`** (`@RollerCleaning=1`, `@BottomPlateCleaning=1`, `ControlMode=Common\nSetSilent=ON|OFF`)
  - **ถูกบล็อกอย่างชัดเจนบน `IVEC_XML`:** `CanonMaintenance.isActionSupported(...)` คืน `false`, `CanonMaintenance.buildPayload(...)` โยน `IllegalArgumentException` (ห้าม fallback ไปส่งไบต์ `BJL_CLASSIC` โดยพลการ!), `PrintMeViewModel` / `PrintJobForegroundService` ปฏิเสธคำสั่ง, และ `MaintenanceScreen` ปิดปุ่ม USB พร้อมแสดงข้อความจาก `unsupportedActionReasonThai(...)` แนะนำให้กดปุ่มหน้าเครื่องแทน (**เลข 6** สำหรับ Roller Clean, **เลข 7** สำหรับ Bottom Plate Clean, และเมนูเครื่อง/Web UI สำหรับ Quiet Mode ถาวร ขณะที่ยังส่ง `SetSilent` ต่อชิ้นงานตอนพิมพ์ BJRaster3 ได้)

### ระบบความปลอดภัยหัวพิมพ์, การยืนยันผล & คู่มือหน้าเครื่อง
1. **Hard 10-Minute Deep-Clean Cooldown (`DEEP_CLEAN_REST_MS = 600_000L`):**
   - นับเวลาและบันทึก **ทันทีที่เขียน payload ลง USB** (`prefs.markDeepCleanDispatched(devKey)` ใน callback `onPayloadSent` เพื่อกันกรณียกเลิกกลางคันหลังเครื่องเริ่มพ่นหมึกแล้ว) แยกเก็บตาม `deviceKey`
   - **บังคับล็อกทั้ง 2 ชั้น:** `PrintJobForegroundService.executeMaintenanceJob` ตรวจ `prefs.getRemainingDeepCleanCooldownMs(devKey) > 0L` และปฏิเสธก่อนส่งไบต์ลง USB และ `MaintenanceScreen` **hard-disable** ทั้งปุ่ม Deep Clean (แสดงนับถอยหลัง `พักหัวพิมพ์อีก MM:SS นาที`) และปุ่มยืนยันใน `DeepCleanConfirmDialog`
2. **Maintenance Verification Tag (`MaintenanceExecutionResult.verifiedByPrinter` -> `MaintenanceRecord.verified`):**
   - `CanonUsbTransport.executeMaintenancePayload` ตรวจว่าได้รับ status response ใหม่หรือการเปลี่ยนสถานะ busy→idle จริงจากเครื่องพิมพ์หรือไม่ (`verifiedByPrinter`) แล้วบันทึกเป็น `MaintenanceRecord.verified` เพื่อแสดงในประวัติ (`"ยืนยันจากเครื่อง"` vs `"ส่งคำสั่งแล้ว (รุ่นนี้ไม่ยืนยันกลับ)"`)
3. **Physical Button Cheat Sheets (`HardwareMaintenanceGuide`):**
   - **MP287 / MP280:** ปุ่มเครื่องมือเลือก `A` (Nozzle Check), `H` (Cleaning), `Y` (Deep Cleaning), `U` (Roller Cleaning), `L` (Bottom Plate Cleaning), Stop 5 วิ (Reset E13/E16)
   - **G2000 / G1000 / G3000 / G4000 (ไม่มีจอ):** กด **Stop/Cancel** นับ **ไฟ Alarm สีส้มกระพริบ 1–8 ครั้ง** + กดค้าง 5 วินาทีรีเซ็ตตัวนับ
   - **G2010 / G1010 / G3010 / G4010 / E3100 (จอ LCD 1 หลัก):** ครอบคลุมครบ **เลข 1–11** (1=Nozzle, 2=Clean, 3=Deep Clean, 4/5=Alignment, 6=Roller, 7=Bottom Plate, 8=Ink Counter Reset, **9=Wi-Fi Direct / โหมดเสริม**, 10=Ink Flush, **11=พิมพ์ Network Config / IP / MAC / Serial**)
4. **Expanded IVEC Telemetry (`IvecStatusParser`):** ถอดรหัส `CIR:` / `CTK:` และ support code `1000`, `1200`, `1300`, `1401`, `1403`, `1485`, `1686`, `1687`, `1688`, `1700`, `1701`, `5100`, `5B00`, `5B01`, `B200` พร้อม `recoveryHint` ภาษาไทย

---

## 3. Screen-Off & Background Printing Architecture (`v0.2.2` Verified in Code)

1. **`PARTIAL_WAKE_LOCK` ต่ออายุรายชิ้นงาน/รายหน้า (`PrintMe::UsbJobWakeLock` / `PrintMe::SystemPrintServiceWakeLock`):**
   - ประกาศ `WAKE_LOCK` และ `REQUEST_IGNORE_BATTERY_OPTIMIZATIONS` (`tools:ignore="BatteryLife"`) ใน `app/src/main/AndroidManifest.xml`
   - ทั้ง `PrintJobForegroundService` และ `PrintMeService` ต่ออายุ `wakeLock.acquire(30 * 60 * 1000L)` ก่อนเริ่มงานและระหว่างความคืบหน้ารายหน้า, อัปเดต `wakeLockHeld = wakeLock.isHeld`, และปล่อย lock ใน `finally` เสมอ
2. **`SpoolManager` (`noBackupFilesDir/spool/`) แบบ Atomic & Strict:**
   - ย้ายพื้นที่เก็บ spool จาก `cacheDir/spool` ไปยัง `context.noBackupFilesDir/spool` เพื่อไม่ให้ Android auto-cache cleanup ล้างไฟล์คิวขณะหน้าจอดับ (และ `pruneOrphanedSpoolFiles` ลบทั้งไฟล์กำพร้าและโฟลเดอร์เก่า `cacheDir/spool` ตอนเปิดแอป)
   - `PrintMeViewModel.startPrint()` ล็อกปุ่มผ่าน `_isEnqueueing` (`"กำลังเตรียมไฟล์เข้าคิว..."`) แล้วเรียก `SpoolManager.spoolSourceStrict(appContext, src)` บน `Dispatchers.IO` ซึ่งตรวจ `usableSpace >= 16 MB`, ตรวจสอบว่าคัดลอกได้ > 0 ไบต์, ลบไฟล์ค้างทันทีหากล้มเหลว, และ **โยน `SpoolException`** (ไม่คืน `content://` URI กลับไปให้เกิด error ตอนจอดับ) ก่อนส่งต่อให้ `PrintJobForegroundService.enqueueSpooledPrint(...)`
3. **`QueuePersistence` (`noBackupFilesDir/print_queue.json`) & Lifecycle Hardening:**
   - บันทึกคิวงานที่รอพิมพ์ลง `print_queue.json` แบบ atomic write (เขียน temp file แล้ว rename ภายใต้ lock), โหลดกลับเมื่อ `PrintJobForegroundService.onCreate()`
   - ใช้ `START_REDELIVER_INTENT` สำหรับ intent เพิ่มงานเข้าคิว และ `START_NOT_STICKY` สำหรับ cancel/clear, ปิด service ด้วย `stopSelfResult(lastStartId)` ภายใน `synchronized(queueLock)`
   - ใช้ per-job cancel flags (`ConcurrentHashMap<String, AtomicBoolean>`) แทน flag เดียว, ใส่ `EXTRA_JOB_ID` ลงในปุ่มยกเลิกบน Notification, และตั้งค่า cancel flag ทุกงานเมื่อ `onDestroy()`
4. **Targeted Device Matching & Non-Blocking USB Monitor (`PrinterTargetIdentity` + `UsbPrinterMonitor`):**
   - จับคู่ `UsbDevice` **ภายใน `UsbSessionLock.withSession`** ด้วย `CanonUsbTransport.resolveTargetDevice(context, target)` เทียบ `vendorId`, `productId`, `serial` (หรือ `lastDeviceName` / เครื่องเดียวใน bus เมื่อไม่มี serial) — **ไม่ fallback ไปพิมพ์ข้ามรุ่น**
   - `UsbPrinterMonitor` ใช้ single-threaded IO dispatcher (`Dispatchers.IO.limitedParallelism(1)`) + `AtomicLong refreshSeq` และ `requestRefresh()` แบบ non-blocking (ใน `PrintMeViewModel.setProfileOverride`, `start()`, และ `BroadcastReceiver`)
5. **Pre/Post-Job Sync & Transfer Stall Deadline (`CanonUsbTransport`):**
   - เปลี่ยนจาก `ensureListening()` ที่เคยเรียก `softReset()` โดยไม่จำเป็น มาเป็น `prepareForPrintJob(...)` และ `awaitPrinterIdleAfterJob(...)`
   - `transferBuffer(...)` ติดตาม `lastProgressMs`, ตรวจการถอดสาย USB ทุกรอบ, หยุดทันทีเมื่อเครื่องพิมพ์ส่งสถานะ fatal error (`PaperJam`, `5B00`, `B200`, `1401` ฯลฯ), และบังคับ stall deadline **90 วินาที** (หรือ **5 นาที** หากติด `PaperOut`/`CoverOpen`) ก่อนเรียก `softReset()` และโยน `IOException` แทนการค้างถาวร
6. **Battery Optimization Guidance:**
   - ตรวจสอบ `PowerManager.isIgnoringBatteryOptimizations(packageName)` และแสดงปุ่มทางลัด `ACTION_REQUEST_IGNORE_BATTERY_OPTIMIZATIONS` บน `HomeScreen`

---

## 4. ฟีเจอร์เสริม Phase 2

- **ID Card Copy Composer (`สำเนาบัตรประชาชน หน้า-หลัง ลง A4 แผ่นเดียว`):** รองรับ `ACTION_SEND_MULTIPLE`, ขนาดบัตรมาตรฐาน `85.6 × 54 มม.` (`100%` / `120%`), corner crop marks, และโหมดขาวดำคมชัด (`ColorMatrix`)
- **2-Up Page Layout (`LayoutMode.TWO_UP`):** พิมพ์ PDF 2 หน้าต่อกระดาษ A4/Letter 1 แผ่น
- **Quiet Mode (`SetSilent=ON/OFF`):** สั่งลดเสียงรายชิ้นงานใน Preview (BJRaster3) และสั่งเปิด/ปิดถาวรบนรุ่น `BJL_CLASSIC`
- **Persistent Print & Maintenance History:** บันทึกประวัติงานพิมพ์และการบำรุงรักษาล่าสุด 25 รายการ (พร้อมสถานะ `verified` สำหรับงานบำรุงรักษา)

---

## 5. UX/UI Redesign & Audit Hardening (`v0.2.2`)

1. **Fixed Brand Theme, Thai Readability & Shape System (`PrintMeTheme.kt`):**
   - ใช้สีหลักแบรนด์ **`#0B4F8C`** แบบตายตัวทั้ง Light/Dark scheme และ **ปิด Material You Dynamic Color** เพื่อไม่ให้สีวอลเปเปอร์ผู้ใช้กลืนอัตลักษณ์แอปหรือทำลายความคอนทราสต์ของสีสถานะ (Error/Warning/Ink)
   - ปรับ Typography scale สำหรับภาษาไทยให้มีขนาดข้อความหลัก **`>= 16sp`** และกำหนดรูปทรงมุมโค้ง **`16dp`** (`Shapes.medium = RoundedCornerShape(16.dp)`) สำหรับการ์ดและองค์ประกอบหลัก
2. **4-Tile Home Screen, Top Printer/Ink Card & Non-Invasive `GET_STATUS` Quick Probe:**
   - จัดระเบียบหน้าแรกเป็น **Top Printer/Ink Status Card** + **4-Tile Quick Actions** (**ไฟล์ PDF**, **รูปภาพ**, **ถ่ายเอกสารบัตรประชาชน**, **พิมพ์หน้าทดสอบ**)
   - การ์ดเครื่องพิมพ์ด้านบนแสดงสถานะเครื่องที่เลือกพร้อม `InkLevelBars` และทางลัดไปยัง `PrinterSelectorScreen`
   - ใช้ **Non-Invasive `GET_STATUS` Quick Probe** ที่ล็อกด้วย **`UsbSessionLock`** ก่อนส่งคำสั่ง `IvecCommands.GET_STATUS` และอ่านผลจาก Bulk-IN (ข้ามการ probe ทันทีเมื่อมีงานพิมพ์หรือบำรุงรักษากำลังถือ USB session lock อยู่ และไม่ส่ง `softReset()`)
3. **`PrinterSelectorScreen` (USB OTG + Phase 3 Wi-Fi Placeholder):**
   - รองรับการสลับและเลือกเครื่องพิมพ์ USB OTG ที่ต่ออยู่จริง พร้อมบันทึก `selectedPrinterKey` ลง `PrintMePreferences`
   - แสดงส่วน **Wi-Fi (Phase 3 Placeholder)** เพื่อวางโครงสร้าง UX ล่วงหน้าสำหรับ IPP Everywhere / AirPrint โดย **ไม่เพิ่มสิทธิ์เครือข่ายใดๆ** (`INTERNET`, `ACCESS_WIFI_STATE`, `CHANGE_WIFI_MULTICAST_STATE`, `NEARBY_WIFI_DEVICES`) ใน `app/src/main/AndroidManifest.xml` เพื่อรักษาความสะอาดของ `offline` flavor
4. **Full-Screen `PreviewScreen`, Single `ModalBottomSheet` & `PrintJobCalculator`:**
   - พรีวิวหน้ากระดาษแบบเต็มพื้นที่พร้อม **แถบสรุปการตั้งค่า 1 บรรทัด (1-line summary bar)** และเปิดการตั้งค่าทั้งหมดใน **`ModalBottomSheet` ชุดเดียว**
   - **`PrintJobCalculator`:** คำนวณจำนวนหน้าที่เลือกจริง (`selectedPages`) และจำนวนแผ่นกระดาษจริงบนปุ่มพิมพ์ โดยคิดตาม `pageRange`, `LayoutMode.TWO_UP`, และ `copies` พร้อม **validate `pageRange`** แบบ real-time (`PageRangeParser`) เพื่อแสดง error และป้องกันการสั่งพิมพ์เมื่อช่วงหน้าไม่ถูกต้อง
5. **Visual `InkLevelBars` (`CIR` `%` + `CTK` Status Tokens):**
   - แสดงแถบสีระดับหมึกแยกช่องสี (`C`/`M`/`Y`/`K`/`BK`) จาก `CanonPrinterStatus.inkStatuses` ที่ `IvecStatusParser` ถอดรหัสไว้ โดยรองรับทั้งค่าเปอร์เซ็นต์จาก `CIR:` (`0–100%`) และ status tokens จาก `CTK:`/`CIR:` (`ปกติ`, `ใกล้หมด`, `หมด`, `ไม่ทราบระดับ (UK)`, `ไม่พบตลับ`)
6. **Persisted User Preferences (`PrintMePreferences.kt`):**
   - บันทึกและกู้คืนค่า `scaleMode` (`FIT`/`FILL`), `layoutMode` (`SINGLE`/`TWO_UP`), **per-printer `safeBottomMargin`** (แยกตาม `deviceKey` ของแต่ละเครื่องพิมพ์ เช่น รุ่นตระกูล G vs MP), และ `selectedPrinterKey` ข้ามการเปิดแอป

---

## 6. สิ่งที่ยังต้องทดสอบบนเครื่องพิมพ์และมือถือจริง

1. **Golden USB Wire Captures (`usbmon` / Wireshark):** ตรวจสอบไบต์ของ BJRaster3, `IVEC_XML` (`cmdtocanonij3`), และ `BJL_CLASSIC` (`cmdtocanonij2`) เทียบกับไดรเวอร์ Canon จริงบน **MP287**, **G2000**, และ **G2010**
2. **BJL `GET_STATUS` Response Behavior:** ยืนยันว่าเครื่องพิมพ์ตระกูล `BJL_CLASSIC` (`MP287`, `G2000`) ตอบกลับทาง Bulk-IN หรือไม่ (`verified = false` ในประวัติเมื่อเครื่องไม่ตอบกลับ) และทดสอบ `awaitPrinterIdleAfterJob` หลังจบหน้าสุดท้าย
3. **USB OTG VBUS Power Drop:** ทดสอบการพิมพ์ปิดหน้าจอจำนวนหลายสิบหน้า และ Deep Clean 150 วินาทีบนมือถือ Android จริงร่วมกับสาย OTG แบบมี/ไม่มีไฟเลี้ยงแยก
4. **OEM Background Killers & Android 14/15/16 FGS Limits:** ทดสอบจริงบน MIUI/HyperOS, ColorOS, FuntouchOS, OneUI เพื่อตรวจผลของ Doze / app standby เมื่อปิดหน้าจอนาน
5. **Physical Button & Blink/LCD Verification:** ตรวจสอบเลขเมนูหน้าเครื่องจริง (`เลข 1–11` บน G2010, `ไฟกระพริบ 1–8` บน G2000, `A/H/Y/U/L` บน MP287)

---

## 7. Phase 3 Roadmap (เรียงตามลำดับความสำคัญ)

1. **Priority 1 — Wi-Fi IPP Everywhere + AirPrint + eSCL:**
   - ค้นหาเครื่องพิมพ์/สแกนเนอร์ผ่าน mDNS (`NsdManager`) และพิมพ์/สแกนผ่านเครือข่าย (IPP PDF/PWG Raster + eSCL) เพื่อให้พิมพ์กับ Canon รุ่นใหม่และเครื่อง Wi-Fi ได้โดยไม่ต้องใช้สาย USB OTG
2. **Priority 2 — PWG-over-IVEC สำหรับเครื่อง Canon `NCCe` (`G2020` / `G3020` / `TS3400`):**
   - เก็บ USB wire capture จริง (`CNCL_GetSendDataPWGRasterCommand`) ก่อนสร้าง encoder PWG-over-IVEC และปลดล็อกการบล็อก `isUnsupportedNcceModel` อย่างปลอดภัย
3. **Priority 3 — Flatbed USB Scanning (`pixma` protocol `0xdb20..0xd420`):**
   - รองรับการสแกนเอกสารและถ่ายเอกสารผ่าน Scanner Class Interface (`ff/00/ff`) บนสาย USB เส้นเดียวกันสำหรับเครื่อง All-in-One (`MP287`, `G2010`, `G3000`)

---

### Resume Checkpoint Note
- Phase 1 commit `f9ae6db` pushed to `origin/main`.
- Phase 2 (`v0.2.0`) verified and tagged.
- Phase 2 Audit Hardening (`v0.2.1`) executed across 3 workers (`core-hardening`, `usb-queue-updater`, `ui-ci-docs`) hardening updater signature/`PackageInfo`/SHA-256 verification, `NCCe` blocking & `IVEC_XML` action gating, hard 10-min Deep Clean cooldown, atomic `noBackupFilesDir/spool` + `print_queue.json`, `resolveTargetDevice` + 90s/5m stall deadline, per-job cancel flags, and `ci.yml`/`release.yml` gates.
- PR #2 (`feat/ux-ui-redesign`, commit `588bb32` merged to `main` via `2ccd138`) introduced initial brand theme, 1-line settings summary, sheet count preview, OTG step instructions, and `.kotlin/` gitignore.
- `v0.2.2` UX/UI Redesign & Audit Hardening (`feat/ux-ui-v0.2.2`, `versionCode = 4`, `versionName = "0.2.2"`): fixed `#0B4F8C` brand theme (dynamic color disabled) + Thai `>=16sp` typography + `16dp` rounded shapes, 4-tile Home screen with top Printer/Ink card & `UsbSessionLock`-guarded non-invasive `GET_STATUS` quick probe, `PrinterSelectorScreen` (USB OTG + Phase 3 Wi-Fi placeholder with zero network permissions), full-screen `PreviewScreen` with 1-line summary bar + single `ModalBottomSheet` settings + `PrintJobCalculator` exact page/sheet counts & `pageRange` validation, visual `InkLevelBars` (`CIR` `%` + `CTK` status tokens), and persisted `scaleMode`/`layoutMode`/per-printer `safeBottomMargin`/`selectedPrinterKey`.
- `v0.3.0` (`versionCode = 5`, `versionName = "0.3.0"`): Merged PR #4 whole-app 3-tab UX/UI overhaul + HP LaserJet Pro M12a / ZjStream `-z2` support.

---

## 8. Multi-Protocol Expansion: HP LaserJet Pro M12a (`ZjStream -z2` + `JBIG1` + `PJL`, `v0.3.0`)

1. **`PageRasterEncoder` & `PrinterProtocolFamily`:** แยกสายการเข้ารหัสออกเป็น `CANON_BJRASTER3` (`CanonBjlEncoder`) และ `HP_ZJSTREAM_Z2` (`HpZjStreamEncoder`) ผ่าน interface `PageRasterEncoder` โดย `DocumentPrintPipeline` สร้าง encoder ตาม `profile.protocolFamily` และคำนวณ `options.contentBoxPx(dpi, areaW, areaH)` ให้ตรงขนาดพื้นที่พิมพ์จริงของ HP M12a (`A4: 4768×6824`, `Letter: 4908×6408`, `A6/4×6": 2304×3342` ที่ `600 DPI / Bpp=2`)
2. **Pure-Kotlin Streaming `Jbig1Encoder` (`ITU-T T.82`):** เข้ารหัส JBIG1 แบบ single-layer (`D=0, P=1, L0=128, MX=0, MY=0, ORDER=0x03, OPTIONS=0x5C` พร้อม `LRLTWO` + `TPBON` + QM Arithmetic Coder) ใช้ RAM เพียง `O(bytesPerLine)` (~2 scanline buffers) และปล่อย `ZJT_JBIG_BID` ขนาดไม่เกิน `65536` ไบต์แบบสตรีม (พร้อม 4-byte alignment + `ExtraPad = 16` ที่ chunk สุดท้าย) โดยตรวจสอบไบต์ตรงกับ `OpenPrinting/foo2zjs -z2 -P -L0` แบบ byte-for-byte
3. **Protocol-Isolated `CanonUsbTransport` & `HpPjlStatusParser`:** ส่งและอ่านเฉพาะ HP PJL (`@PJL INFO STATUS`, `@PJL USTATUS`, `@PJL EOJ`) สำหรับสาย `HP_ZJSTREAM_Z2` (ไม่ส่ง Canon IVEC XML ข้ามสาย) พร้อมตัวช่วย **`switchHpSmartInstallToPrinterMode`** (SCSI CBW `0xD0` ตามมาตรฐาน `usb_modeswitch`) สำหรับเครื่อง HP LaserJet Pro M12a/M12w/P1102 ที่เปิดโหมด Smart Install CD-ROM มาจากโรงงาน
4. **`MaintenanceProtocol.HP_PJL` Safety Gate & Monochrome Laser UI (`v0.3.0` UI):** ปิดคำสั่งล้างหัวพิมพ์/ซับหมึก/Quiet Mode ทั้งใน `CanonMaintenance`, `PrintMeViewModel`, `MaintenanceScreen`, `PreviewScreen` (ล็อกขาวดำในแถบ quick-toggle + bottom sheet + ป้าย `EconoMode` / `FastRes 1200`), `SettingsScreen`, และ `PrintMeService` (`COLOR_MODE_MONOCHROME`) พร้อมคู่มือไฟ LED/แก้กระดาษติดสำหรับโทนเนอร์ **HP 79A (CF279A)**
