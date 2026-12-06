# PrintMe (`print-me`) — Phase 2 Architecture & Audit (`v0.2.0`)

เอกสารนี้อธิบายสถาปัตยกรรม การออกแบบโปรโตคอล USB และจุด trade-off สำหรับ **PrintMe Phase 2 (`v0.2.0`)** ทั้งในมุมการใช้งานจริงและเพื่อให้ **"เอไอสายรีด" (Ruthless Reviewer AI)** ใช้ตรวจช่องโหว่ วางแผน Phase 3 และวิจารณ์ข้อจำกัดทางฮาร์ดแวร์/OS ได้อย่างตรงจุด

---

## 1. End-to-End GitHub Releases Self-Update (`v0.2.0+`)

แยก build flavor ชัดเจนตั้งแต่ compile time เพื่อให้สาย Privacy/F-Droid มั่นใจได้ 100%:

- **`github` flavor (`io.printme.app.github`)**:
  - `SELF_UPDATE_ENABLED = true`, `DEFAULT_GITHUB_REPO = "thanadet2536-code/print-me"`
  - มีสิทธิ์ `INTERNET` และ `REQUEST_INSTALL_PACKAGES` เฉพาะใน `app/src/github/AndroidManifest.xml`
  - **Release Lookup & Fallback (`AppUpdater.kt`):** เช็ก `https://api.github.com/repos/<owner>/<repo>/releases/latest` ก่อน หากได้ `HTTP 404` (เช่น มีเฉพาะ pre-release หรือเพิ่งปล่อย tag) จะ fallback ไปยัง `/releases?per_page=5` และคัด release แรกที่มีไฟล์ `.apk`
  - **Flavor Asset Selection:** เลือก `.apk` ที่ชื่อมี `github` และไม่ใช่ `unsigned` ก่อน หากไม่มีจึง fallback ไปยัง APK อื่น พร้อมบันทึก `apkSizeBytes` และ `publishedAt`
  - **SHA-256 Verification:** ตรวจสอบ hash จากไฟล์ `<apkName>.sha256` ก่อน และหากไม่มีจะไปจับคู่บรรทัดชื่อไฟล์ใน `SHA256SUMS.txt` แทน — ห้ามติดตั้งถ้าลิงก์ไม่ใช่ `https://` หรือ checksum ไม่ตรง
  - **`VersionComparator` Flavor Suffix Stripping:** ลบ suffix `-github`, `-offline`, `-debug` ออกวนซ้ำก่อนเช็กเครื่องหมาย `-` ของ SemVer pre-release เพื่อให้ `0.2.0-github` และ `0.2.0-github-debug` เทียบเท่ากับ `v0.2.0` (`isNewer("v0.2.0", "0.2.0-github") == false`) ในขณะที่ `0.2.0-beta1` ยังถูกมองเป็น pre-release ตามปกติ
  - **12-Hour Startup Update Badge:** เมื่อเปิดแอป `PrintMeViewModel` จะเช็กอัปเดตอัตโนมัติ (ถ้า `autoCheckUpdates == true` และเกิน 12 ชั่วโมงจากครั้งล่าสุด) แล้วแสดงแบนเนอร์แจ้งเตือนบน `HomeScreen` โดยไม่ขัดจังหวะการทำงาน
  - **Signing Keystore Continuity:** การกดอัปเดตทับบน Android จะสำเร็จเมื่อ APK เก่าและใหม่เซ็นด้วย Release Keystore เดียวกัน (ตั้งค่า `KEYSTORE_BASE64`, `KEYSTORE_PASSWORD`, `KEY_ALIAS`, `KEY_PASSWORD` ใน GitHub Actions Secrets ของ `.github/workflows/release.yml`)
- **`offline` flavor (`io.printme.app`)**:
  - `SELF_UPDATE_ENABLED = false` และตรวจสอบใน CI ด้วย `aapt2 dump permissions` ว่าไม่มีทั้ง `android.permission.INTERNET` และ `REQUEST_INSTALL_PACKAGES`

---

## 2. Dual-Generation Canon USB Maintenance Engine (`CanonMaintenance`)

เครื่องพิมพ์ Canon PIXMA / MegaTank ต่างยุคใช้คำสั่งบำรุงรักษาคนละโปรโตคอล PrintMe Phase 2 จึงรองรับทั้ง 2 ยุคแบบอัตโนมัติพร้อมปุ่มสลับ manual override (`MaintenanceProtocol.AUTO | IVEC_XML | BJL_CLASSIC`):

| โปรโตคอล | รุ่นเป้าหมาย (ตัวอย่าง) | โครงสร้าง Wire Format (Byte-Exact) |
|---|---|---|
| **`IVEC_XML`** (`cmdtocanonij3`) | Canon ปี 2018+: `G2010`, `G1010`, `G3010`, `G4010`, `E3100`, `TS3100` (`PID 0x183A, 0x1839, 0x183B`) | `StartJob(servicetype="maintenance")` + **NUL padding (`0x00` ยาวเท่า `StartJob` เป๊ะ)** + `<ivec:operation>Cleaning\|TestPrint</ivec:operation>` + `EndJob(servicetype="maintenance")` |
| **`BJL_CLASSIC`** (`cmdtocanonij2`) | Canon รุ่นคลาสสิก: `MP287`, `G2000`, `G1000`, `G3000`, `iP2700`, `MP230`, `MG2400/MG2500`, `MG2900/MG3000/E470` | `START_JOB_V1` + `MODE_SHIFT_V1` + `1B 5B 4B 02 00 00 1F` + `"BJLSTART\n<cmd>\nBJLEND\n"` + `END_JOB_V1` |

### ตารางคำสั่งที่รองรับ (`MaintenanceAction` & `InkGroup`)
- `NOZZLE_CHECK`: `IVEC_XML` (`TestPrint` `type=nozzle_check`) / `BJL_CLASSIC` (`@TestPrint=NozzleCheck`)
- `CLEAN_REGULAR`: `IVEC_XML` (`Cleaning` `type=regular`, `inkgroup=all|black|color`) / `BJL_CLASSIC` (`@Cleaning=1ALL|1BLACK|1COLOR`)
- `CLEAN_DEEP`: `IVEC_XML` (`Cleaning` `type=deep`, `inkgroup=all|black|color`) / `BJL_CLASSIC` (`@Cleaning=2ALL|2BLACK|2COLOR`)
- `ROLLER_CLEAN`: `BJL_CLASSIC` (`@RollerCleaning=1` — ล้างลูกยางดึงกระดาษ)
- `BOTTOM_PLATE_CLEAN`: `BJL_CLASSIC` (`@BottomPlateCleaning=1` — เช็ดคราบหมึกแผ่นรองด้านล่าง)
- `QUIET_MODE_ON` / `QUIET_MODE_OFF`: `BJL_CLASSIC` (`ControlMode=Common\nSetSilent=ON|OFF`)
- `STATUS_REFRESH`: ส่ง `IvecCommands.GET_STATUS` และอ่านผลกลับจาก USB Bulk-IN endpoint

### ระบบความปลอดภัยหัวพิมพ์ & คู่มือหน้าเครื่อง
1. **10-Minute Deep-Clean Rest Cooldown (`DEEP_CLEAN_REST_MS = 600_000L`):** บันทึกเวลา `last_deep_clean_ms` และนับจำนวน Deep Clean ในรอบ 24 ชั่วโมง (`getDeepCleanCountLast24h`) หาก ≥ 2 ครั้งจะเตือนเรื่องหมึกทิ้งเต็ม (Waste Ink Absorber `5B00`) และแสดงตัวนับถอยหลัง 10 นาทีให้หัวพิมพ์พักลดความร้อน
2. **Physical Button Cheat Sheets (`HardwareMaintenanceGuide`):** คู่มือในตัวแอปสำหรับกรณี USB ไม่ตอบสนองคำสั่งบำรุงรักษา:
   - **MP287:** ปุ่มเครื่องมือ (คีม/ไขควง) เลือก `A` (Nozzle Check), `H` (Cleaning), `Y` (Deep Cleaning), `U` (Roller Cleaning)
   - **G2000 / G1000 / G3000 (ไม่มีจอ):** กดปุ่ม **Stop/Cancel** ค้างแล้วนับ **ไฟส้ม Alarm กระพริบ 1–8 ครั้ง** (1=Nozzle Check, 2=Cleaning, 3=Deep Cleaning, 5=Ink Flush 10 นาที, 7=Bottom Plate, 8=Roller Cleaning; กดค้าง 5 วินาที = รีเซ็ตตัวนับหมึก)
   - **G2010 / G1010 / G3010 (มีจอ LCD 1 หลัก):** กดปุ่มรูปคีม 🔧 ดูเลข **1–11** (1=Nozzle, 2=Clean, 3=Deep Clean, 6=Roller, 7=Bottom Plate, 8=Ink Counter Reset, 10=Ink Flush)
3. **Expanded IVEC Telemetry (`IvecStatusParser`):** ถอดรหัส `CIR:` (เช่น `CIR:BK=100,CL=040;` / `UK`) และ `CTK:` (`SETZ`, `LOW`, `OUT`, `IO`, `IUK`) รวมถึง support code `1000` (กระดาษหมด), `1200` (ฝาเปิด), `1300` (กระดาษติด), `1401/1403/1485` (ตลับหัวพิมพ์ผิดพลาด), `1686/1687/1688` (หมึกหมด/ไม่รู้ระดับ), `1700/1701` (ซับหมึกใกล้เต็ม), `5100` (แคร่หัวพิมพ์ติด), `5B00/5B01` (ซับหมึกเต็ม), `B200` (หัวพิมพ์/ไฟผิดปกติ) พร้อม `recoveryHint` ภาษาไทย

---

## 3. Screen-Off & Background Printing Architecture

แก้ปัญหาหลักของ Android เวลาผู้ใช้กดสั่งพิมพ์แล้วล็อกหน้าจอ หรือสลับแอปไปทำงานอื่น:

1. **`PARTIAL_WAKE_LOCK` (`PrintMe::UsbJobWakeLock`):**
   - เพิ่ม `<uses-permission android:name="android.permission.WAKE_LOCK" />` ใน `app/src/main/AndroidManifest.xml`
   - ทั้ง `PrintJobForegroundService` และ `PrintMeService` (System PrintService) ถือ `PARTIAL_WAKE_LOCK` แบบมี timeout สูงสุด `45 * 60 * 1000L` (45 นาที) ตลอดการส่งสตรีม BJRaster3/Maintenance และปล่อย lock ใน `finally` เสมอ แม้ CPU ปิดหน้าจอ USB bulk transfer ก็ไม่สะดุดกลางหน้า
2. **`UsbSessionLock` + Non-Invasive `probePrinterInfo`:**
   - ปัญหาเดิม: เมื่อผู้ใช้ปลดล็อกจอหรือเปิดแอปกลับมา `MainActivity.onResume()` -> `UsbPrinterMonitor.refreshSync()` จะเรียก `claimInterface(iface, force = true)` เพื่ออ่าน IEEE-1284 Device ID ซึ่งจะไปเตะงานพิมพ์ที่กำลังส่งผ่าน USB อยู่หลุดทันที
   - ทางแก้: เพิ่ม `UsbSessionLock` (`ReentrantLock` + `@Volatile var isBusy`) และ cache `DetectedPrinterInfo` ตาม key `"${deviceName}_${vendorId}_${productId}"` หากมี cache ที่สมบูรณ์แล้วหรือ `UsbSessionLock.isBusy == true` ตัว `probePrinterInfo` จะคืนค่าจาก cache/USB descriptor ทันทีโดยไม่เปิดหรือ claim interface ซ้ำ รวมถึงให้ `PrintMeService` และ `PrintJobForegroundService` ใช้ `UsbSessionLock.lock` ร่วมกัน
3. **`SpoolManager` (`cacheDir/spool/`):**
   - เมื่อแชร์ไฟล์ `content://` มาจาก LINE / Gallery / Files สิทธิ์อ่าน URI ชั่วคราวอาจหมดอายุเมื่อผู้ใช้ออกจากแอปต้นทางหรือหน้าจอดับ
   - `SpoolManager.spoolSourceIfNeeded()` คัดลอก `PdfUri`, `ImageUri` และ `IdCardSheet` (หน้า-หลัง) ลง `cacheDir/spool/` (`Uri.fromFile(...)`) ทันทีตั้งแต่ตอน enqueue บน caller thread และลบไฟล์ชั่วคราวหลังจบงาน รวมถึง `pruneStaleSpoolFiles()` ล้างไฟล์ค้างเกิน 6 ชั่วโมง
4. **FIFO Multi-Job Queue + Dual Notification Channels:**
   - แทนที่พฤติกรรมเดิม (`activeJob?.cancel()`) ด้วย `ConcurrentLinkedQueue` + single sequential consumer coroutine รองรับการกดเพิ่มหลายงาน/หลายคำสั่งบำรุงรักษาเข้าคิวโดยไม่ฆ่างานที่กำลังพิมพ์อยู่
   - เพิ่ม channel `"printme_alerts"` (`IMPORTANCE_DEFAULT`) แจ้งเตือนเมื่อพิมพ์เสร็จหรือเกิดข้อผิดพลาด (เช่น กระดาษหมด `1000` / ฝาเปิด `1200`) ขณะหน้าจอดับ
5. **Battery Optimization Guidance:**
   - ตรวจสอบ `PowerManager.isIgnoringBatteryOptimizations(packageName)` และแสดงการ์ดสถานะพร้อมทางลัดไปหน้า `ACTION_REQUEST_IGNORE_BATTERY_OPTIMIZATIONS` สำหรับมือถือ OEM (Xiaomi/MIUI, ColorOS/OPPO, Vivo, Samsung)

---

## 4. ฟีเจอร์เสริม Phase 2 (`และอื่นๆ`)

- **ID Card Copy Composer (`สำเนาบัตรประชาชน หน้า-หลัง ลง A4 แผ่นเดียว`):** รองรับเลือกภาพด้านหน้า + ด้านหลัง (หรือแชร์รูป 2 รูปพร้อมกันผ่าน `ACTION_SEND_MULTIPLE`) จัดวางครึ่งบน/ครึ่งล่างตามขนาดบัตรมาตรฐาน `85.6 × 54 มม.` (เลือก `100% ขนาดจริง` หรือ `120% ขยายอ่านง่าย`) พร้อมมุมตัด (crop marks) และโหมด **ถ่ายเอกสารขาวดำคมชัด (`ColorMatrix` contrast boost)**
- **2-Up Page Layout (`LayoutMode.TWO_UP`):** พิมพ์ PDF 2 หน้าต่อกระดาษ A4/Letter 1 แผ่นเพื่อประหยัดกระดาษ
- **Quiet Mode (`SetSilent=ON/OFF`):** สั่งปิดเสียงกลไก/ลดความเร็วป้อนกระดาษทั้งระดับงานพิมพ์ (`PrintOptions.quietMode`) และระดับคำสั่งบำรุงรักษาถาวร
- **Persistent Print & Maintenance History:** บันทึกประวัติงานพิมพ์และการล้างหัวพิมพ์ล่าสุด 25 รายการใน `PrintMePreferences` (JSON)

---

## 5. Audit & Critique Prompts สำหรับ "เอไอสายรีด" (Ruthless Reviewer AI)

ข้อจำกัดที่จงใจออกแบบไว้เป็น trade-off และจุดที่ควรให้ AI สายรีดช่วยตรวจสอบ/วางแผนต่อใน Phase 3:

1. **Canon รุ่นใหม่ `NCCe` / PWG-over-IVEC (เช่น `G2020`, `G3020`, `TS3400`):**
   - เครื่องกลุ่มนี้ไม่ใช้ BJRaster3 `ESC (` แต่คาดหวัง `PWG Raster` หรือ `URF` ห่อใน IVEC XML (`CNCL_GetSendDataPWGRasterCommand`) — ปัจจุบันแอปแจ้งเตือนบนการ์ดเครื่องพิมพ์เมื่อตรวจพบ `CMD:NCCe` แต่ยังไม่ได้สร้าง encoder PWG-over-IVEC
2. **USB OTG VBUS Power Drop เมื่อมือถือปิดหน้าจอ:**
   - มือถือบางรุ่น (เช่น MediaTek/Snapdragon ราคาประหยัด หรือสาย OTG ที่ไม่ได้ต่อไฟเลี้ยง) อาจลดไฟ OTG หรือตัดโหมด Host เมื่อแบตต่ำ แม้ถือ `PARTIAL_WAKE_LOCK` แล้ว
   - ควรมีระบบทดสอบ OTG keep-alive ping หรือแนะนำ powered USB-C hub อย่างชัดเจนเมื่อเกิด `IOException` กลางงาน
3. **Android 14/15 `connectedDevice` Foreground Service Limits & `UsbDevice` Re-enumeration:**
   - เมื่อเครื่องพิมพ์หลับ (Auto Power Off) หรือ reset USB bus ระหว่างล้างหัวพิมพ์ 150 วินาที `device.deviceName` (`/dev/bus/usb/001/002`) อาจเปลี่ยนเป็น `/003` — ปัจจุบันมี fallback จับคู่ใหม่ไม่ได้ หากสายหลุดจะแจ้ง error และต้องกดเชื่อมต่อใหม่
4. **MegaTank CISS Telemetry Accuracy (`CIR:` / `CTK:`):**
   - เครื่องตระกูล G1000/G2000/G2010 **ไม่มีเซนเซอร์ลูกลอยวัดระดับน้ำหมึกจริง** ตัวเลขมาจาก Software Dot Counter จึงอาจแสดง `100%` หรือ `UK (Unknown)` จนกว่าผู้ใช้จะดูช่องใสหน้าเครื่องและรีเซ็ตด้วยปุ่ม Stop 5 วินาที
5. **Phase 3 Candidate — Flatbed USB Scanning (SANE `pixma` protocol `0xdb20..0xd420`) & Wi-Fi IPP/AirPrint:**
   - All-in-One อย่าง `MP287`, `G2010`, `G3000`, `MG2500` มี Scanner Class Interface (`ff/00/ff`) อยู่บนสาย USB เส้นเดียวกัน สามารถต่อยอดสแกน PDF หลายหน้า + ถ่ายเอกสารตรงเข้าแอปได้โดยไม่ต้องพึ่ง Wi-Fi

### คำถามพร้อมก๊อปปี้ไปถาม "เอไอสายรีด"
> 1. จาก `docs/PHASE2_ARCHITECTURE_AND_AUDIT.md` ของโปรเจกต์ `print-me` (Android Kotlin + Jetpack Compose + USB OTG Canon BJRaster3/IVEC): จงจับผิด race condition ระหว่าง `PrintJobForegroundService`, `PrintMeService` (Android System PrintService), `UsbPrinterMonitor` และ `CanonUsbTransport` โดยเฉพาะกรณี `ACTION_USB_DEVICE_DETACHED`, เครื่องพิมพ์พักหน้าจอ/Auto-Sleep, และการเปลี่ยน USB bus address หลัง Deep Clean
> 2. วิเคราะห์ความเสี่ยงของการใช้ `PARTIAL_WAKE_LOCK` + `FOREGROUND_SERVICE_TYPE_CONNECTED_DEVICE` บน Android 14/15/16 (Doze mode, OEM killer, FGS timeout, และ URI permission revocation) ว่ามีจุดไหนที่ `SpoolManager` และ `PrintJobForegroundService` ยังหลุดได้บ้าง
> 3. ออกแบบ Phase 3 Roadmap สำหรับ (ก) PWG-over-IVEC สำหรับเครื่อง Canon `NCCe` (`G2020`/`G3020`), (ข) Flatbed USB Scanner (`pixma` protocol `0xdb20/0xd820/0xd920/0xd420`) เพื่อทำแอปสแกน-ถ่ายเอกสารครบวงจร และ (ค) โหมด Wi-Fi IPP/AirPrint + eSCL แบบไร้โฆษณา

---

### Resume Checkpoint Note
- Phase 1 commit `f9ae6db` pushed to `origin/main`.
- Phase 2 (`v0.2.0`) built via 3-worker `/swarm` (`core-maint`, `bg-engine`, `ui-docs`), verified with `:core:canon-bjl:test`, `:app:testOfflineDebugUnitTest`, `:app:testGithubDebugUnitTest`, `:app:lintOfflineDebug`, `aapt2` offline zero-network check, and released as git tag `v0.2.0`.
