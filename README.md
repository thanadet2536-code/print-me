# PrintMe (`print-me`)

แอปสั่งพิมพ์ Android แบบ Open-Source, ไร้โฆษณา, ไร้การติดตาม, พัฒนาด้วย Kotlin + Jetpack Compose สำหรับเครื่องพิมพ์ **Canon PIXMA** (BJRaster3), **Epson EcoTank / L-Series** (ESC/P-R), **Fuji Xerox / Brother Laser** (`brlaser` PJL+`1030m`), **HP Laser 107a / Samsung** (QPDL/SPL), **HP LaserJet Pro** (ZjStream / JBIG1), และ **เครื่องพิมพ์เลเซอร์ PCL 5e** ที่ต่อผ่านสาย **USB OTG** โดยเฉพาะ

> **ข้อจำกัดความรับผิดชอบ (Disclaimer):** โปรเจกต์อิสระแบบ Clean-Room (GPL-3.0-or-later) ไม่มีความเกี่ยวข้องหรือได้รับการรับรองจาก Canon Inc., Seiko Epson Corp., HP Inc., Brother Industries, Samsung Electronics, FUJIFILM Business Innovation, Kyocera, Ricoh หรือ NokoPrint LLC ชื่อทางการค้าทั้งหมดเป็นทรัพย์สินของเจ้าของสิทธิ์นั้นๆ

---

## เครื่องพิมพ์ที่รองรับและขอบเขตใน `v0.5.0` (USB OTG)

ใช้โปรโตคอล **IVEC XML + Canon BJRaster3 (`ESC (` + PackBits)** สำหรับ Canon PIXMA, **ESC/P-R (`REMOTE1` + `setq`/`setj`/`dsnd` PackBits RGB3) + `@BDC ST2`** สำหรับ Epson L-Series/EcoTank, **Zenographics ZjStream (`-z2 -P -L0`) + ITU-T T.82 JBIG1** สำหรับ HP M12a/P1102, **`brlaser` (`@PJL` + Mode `1030m`)** สำหรับ Fuji Xerox P115b & Brother Laser, **QPDL v2 + Compression `0x11` (SpliX)** สำหรับ HP Laser 107a / Samsung SPL, และ **PCL 5e (`ESC *b2M` TIFF PackBits)** สำหรับเลเซอร์สำนักงาน:

| รุ่น / ตระกูล | USB VID:PID | หมายเหตุ |
|---|---|---|
| **Canon PIXMA MP287 / MP280** | `04A9:1746` | 13-slot CMYK, `SetSilent=ON/OFF`, `ESC (P` 6 ไบต์, `ESC (T`, 300/600 DPI สี & ขาวดำ, บำรุงรักษาแบบ `BJL_CLASSIC` |
| **Canon PIXMA G2000 / G2010** *(รวม G1000 / G1010 / G3010 / G4000)* | `04A9:1795`, `183A`, `1796`, `1839`, `181D` | 7-slot KCMY, `ESC (P` 9 ไบต์ (`0xff`), `ESC (v`, **Safe Bottom Margin** เว้นขอบล่าง 20 มม., `G2010/G1010/G3010` ใช้ `IVEC_XML`, `G2000/G1000` ใช้ `BJL_CLASSIC` |
| **รุ่นพี่น้อง BJRaster3** | หลายรุ่น | `iP2700 / iP2770`, `MP250 / MP258`, `MP230 / MP237`, `MP495`, `MG2400 / MG2500 / MG2570S`, `MG2900 / MG3000 / E460 / E470`, `E3100 / TS3100` |
| **Epson EcoTank & L-Series (รุ่นขยาย)** *(L120 / L130 / L210 / L220 / L310 / L360 / L380 / L1210 / L3110 / L3210 / L3250 / L3550 / L4260 / L5290)* | `04B8:0873`, `08D1`, `1142`, `1143`, `1186`, `1188`–`118B`, `11B9`, `11C8` | แทงก์หมึก **Epson 003 / 664 (CMYK)**, สตรีม **ESC/P-R (360 DPI สี/ขาวดำ, มาตรฐาน/ละเอียดสูง, โหมดเงียบ `US`)**, อ่านสถานะ `@BDC ST2` และสั่ง **Nozzle Check / ล้างหัวพิมพ์ปกติ** ผ่าน **Epson Remote Mode (`REMOTE1`)** |
| **Fuji Xerox DocuPrint P115b / M115b / P225d** *(รวม P115w / M115w / M115z / P265dw / M225dw)* | `0550:*` (`HBP` / `XL2HB`) | เลเซอร์ขาวดำ (**CT202137 / CT202330**, ดรัม **CT351005 / CT351055**), สตรีม **`brlaser` (PJL + Mode `1030m` 600 DPI / EconoMode 300 DPI)**, อ่านสถานะ **PJL** และคู่มือรีเซ็ตดรัม/แก้กระดาษติด |
| **Brother Laser HL-L2320D / HL-1110 / HL-1210W / DCP-1510** *(รวม HL-L2360D / DCP-1610W / DCP-L2540DW / MFC-L2700D)* | `04F9:0033`–`03BC` (28 PIDs) | เลเซอร์ขาวดำ (**TN-1000 / TN-2360**, ดรัม **DR-1000 / DR-2355**), สตรีม **`brlaser` (PJL + Mode `1030m` 600 DPI / EconoMode 300 DPI)**, อ่านสถานะ **PJL**, คู่มือปุ่ม Go 3x / Duplex Jam / Drum Reset *(ไม่จับคู่ผิดกับ Brother InkTank `DCP-T*`)* |
| **HP Laser 107a / MFP 135a & Samsung ML-2165 / M2020** *(รวม 107w / 135w / M2070 / ML-1660 / ML-1670 / ML-1865 / SCX-3405)* | `03F0:E82A`–`F22A`, `04E8:326C`–`3469` | เลเซอร์ขาวดำ (**HP 107A W1107A / MLT-D101S / MLT-D111S**), สตรีม **QPDL v2 + Compression `0x11` (600 DPI / EconoMode 300 DPI)**, อ่านสถานะ **PJL** และคู่มือไฟ Status/Toner/Cancel |
| **HP LaserJet Pro M12a / M12w** *(รวม P1102 / P1102w / P1566 / P1606dn)* | `03F0:942A`, `952A`, `002A`, `032A`, `2B17`, `022A` | เลเซอร์ขาวดำ **HP 79A (CF279A)**, สตรีม **ZjStream `-z2` + JBIG1 (`Bpp=2, 600x600, MX=0`)** + EconoMode (300 DPI), สถานะ/ยกเลิกผ่าน **HP PJL**, รองรับปุ่มสลับ **HP Smart Install (CD-ROM -> Printer Class 7)** ในตัว |
| **เครื่องพิมพ์เลเซอร์ PCL 5e** *(HP LaserJet 1022 / 1320 / P2035 / P2055 / M402 / M404, Kyocera ECOSYS / FS-1020 / 1320, Ricoh SP 230/311, Fuji Xerox P255/P355, Brother HL-L5xxx)* | `03F0:1D17`/`2C17`/`5C17`, `0482:000E`–`069B`, `05CA:*` | เลเซอร์สำนักงานขาวดำมาตรฐาน **PCL 5e (`ESC *b2M` TIFF PackBits 300/600 DPI + `ESC *b{n}Y` blank skip)**, อ่านสถานะ **PJL**, คู่มือไฟสถานะ / Fuser Safety / Config Page |
| **Canon รุ่นใหม่ `NCCe`-only (`G2020`, `G3020`, `TS3400` ฯลฯ)** | — | **ถูกบล็อกชั่วคราวใน `v0.5.0`** ทั้งการพิมพ์และการบำรุงรักษา เพื่อป้องกันการส่งคำสั่ง BJRaster3 / IVEC รุ่นเก่าที่ไม่เข้ากัน (รอ PWG-over-IVEC ใน Phase 3 หลังเก็บ wire capture จากเครื่องจริง) |

---

## ฟีเจอร์หลัก (Phase 1, Phase 2, Audit Hardening, UX/UI Overhaul, Multi-Brand Lasers — `v0.5.0`)

### 1. การพิมพ์เอกสาร & ระบบจัดการหน้ากระดาษ
- **3-Tab Bottom Navigation (`พิมพ์` / `บำรุงรักษา` / `ตั้งค่า`):**
  - แท็บ **พิมพ์ (`HomeScreen`)** แบบ 1 หน้าจอไม่รก: การ์ดเครื่องพิมพ์+หมึก/โทนเนอร์แบบกระชับด้านบน (พร้อมปุ่มสลับ **HP Smart Install** เมื่อตรวจพบ), การ์ดเลือกงานหลัก (**PDF**, **รูปภาพ** ผ่าน Android Photo Picker, **ถ่ายเอกสารบัตรประชาชน**, **หน้าทดสอบ**), และแสดงเตือนแบตเตอรี่/ประวัติเฉพาะเมื่อมีข้อมูล
  - แท็บ **บำรุงรักษา (`MaintenanceScreen`)** พร้อมจุดแจ้งเตือนหมึก/ซับหมึก, ปุ่มดูแลหัวพิมพ์ 3 ขั้นตอนสำหรับ Canon อิงก์เจ็ต, ปุ่ม Nozzle Check / ล้างหัวพิมพ์ปกติ + คู่มือหมึก **Epson 003 / Power Cleaning** สำหรับ **Epson EcoTank / L-Series**, และหน้าข้อมูลโทนเนอร์ & สถานะ **PJL (`HP_PJL` / `LASER_PJL`)** พร้อมคู่มือแยกตามตระกูลสำหรับ **HP M12a**, **Fuji Xerox P115b**, **Brother Laser**, **HP 107a / Samsung**, และ **PCL 5e**
  - แท็บ **ตั้งค่า (`SettingsScreen`)** รวมเครื่องพิมพ์/โปรไฟล์รุ่น/Diagnostics (`BrLaser`, `QPDL/SPL`, `PCL5e`), ค่าเริ่มต้นการพิมพ์, แบตเตอรี่เบื้องหลัง, `PrintService`, ประวัติงานพิมพ์ทั้งหมด (พร้อมปุ่มล้าง), และตัวอัปเดต GitHub
  - รับ **Share / Open With** (`ACTION_SEND`, `ACTION_VIEW`, และ `ACTION_SEND_MULTIPLE` สำหรับแชร์ภาพหน้า-หลังบัตรประชาชน) จาก LINE, Gallery, Files, Chrome และลงทะเบียนเป็น **Android System `PrintService`** *(พร้อมแปลง `PageRange` หน้าเลือกจาก Android system print dialog)*
- **ID Card Copy (ถ่ายเอกสารบัตรประชาชน หน้า-หลัง ลง A4):** **ถ่ายรูปจากกล้องได้โดยตรง** (`TakePicture` + `PrintMeCameraFileProvider` โดยไม่ขอสิทธิ์ `CAMERA`) หรือเลือกจาก Photo Picker, จัดวางขนาด `85.6 × 54 มม.` (`100%` / `120%`) พร้อมมุมตัด, โหมดขาวดำคมชัด, และกดย้อนกลับจาก Preview แล้วกลับมาหน้าบัตรประชาชนได้ทันที
- **2-Up Page Layout (`TWO_UP`) & Quiet Mode (`SetSilent` / `Epson US`):** พิมพ์ 2 หน้าต่อ 1 แผ่น และลดเสียงกลไกเครื่องพิมพ์ (Canon และ Epson)
- **Interactive Print Preview (`PreviewScreen` + `PrintJobCalculator`):** ตัวอย่างขาวดำทันที 0ms (GPU `ColorFilter`), **Pinch-to-Zoom (1x–3x) / Pan / Double-Tap Zoom**, ปัดเปลี่ยนหน้า, แถบสลับเร็ว (`สี/ขาวดำ` + `- 1 ชุด +` ไม่โหลดภาพซ้ำ), ปุ่ม `"เฉพาะหน้านี้"`, debounce ช่วงหน้า, แคปชันอธิบายเส้นประขอบปลอดภัย, และปุ่ม `"พิมพ์เลย"` ทั้งในแถบล่างและใน `ModalBottomSheet`
- **ประหยัดแรม (Banded Streaming):** เรนเดอร์ทีละแถบ 256 บรรทัด ป้องกัน OOM แม้พิมพ์หลายหน้า (รวมสตรีม **JBIG1** สำหรับ HP ZjStream, **ESC/P-R PackBits RGB3** สำหรับ Epson, **`brlaser` Mode `1030m`** สำหรับ Fuji Xerox / Brother, **QPDL v2 Algo `0x11`** สำหรับ HP 107a / Samsung, และ **PCL 5e TIFF PackBits** สำหรับเลเซอร์สำนักงาน)

### 2. พิมพ์ปิดจอ & คิวงานเบื้องหลัง (Screen-Off Printing + Persisted Queue)
- **`PARTIAL_WAKE_LOCK` + `UsbSessionLock` + `PrinterTargetIdentity`:** ต่ออายุ WakeLock (`30` นาที) ต่อชิ้นงานและต่อหน้าทั้งใน `PrintJobForegroundService` และ `PrintMeService`, ล็อก USB session ป้องกัน probe ขัดจังหวะ, และจับคู่เครื่องพิมพ์ด้วย `resolveTargetDevice` (VID/PID + Serial/DeviceName ไม่ตกไปพิมพ์ข้ามรุ่น) พร้อม `UsbPrinterMonitor.requestRefresh()` แบบ single-thread IO
- **Atomic `SpoolManager` (`noBackupFilesDir/spool/`):** คัดลอก `content://` ลงพื้นที่ `noBackupFilesDir/spool` บน `Dispatchers.IO` ผ่าน `spoolSourceStrict` (ตรวจพื้นที่ว่าง >= 16 MB, ล้มเหลวแล้วโยน `SpoolException` ทันที ไม่ fallback กลับไปใช้ URI ชั่วคราว) และเก็บกวาดไฟล์ค้าง/โฟลเดอร์เก่า `cacheDir/spool` ตอนเปิดแอป
- **Persisted FIFO Queue & Per-Job Cancel:** บันทึกคิวลง `noBackupFilesDir/print_queue.json` แบบ atomic write (`QueuePersistence`), ใช้ `START_REDELIVER_INTENT` / `START_NOT_STICKY` + `stopSelfResult`, และแยก `jobCancelFlags` รายงานพร้อมปุ่มยกเลิกรายงาน/ล้างคิวและช่องแจ้งเตือนแยก (`printme_alerts`)
- **Non-Invasive Sync & Stall Deadline:** ใช้ `prepareForPrintJob` + `awaitPrinterIdleAfterJob` แทนการส่ง `softReset()` สุ่มสี่สุ่มห้า (พร้อมรอ `@PJL USTATUS` อย่างนุ่มนวลหลัง `@PJL EOJ`), และกำหนด stall deadline **90 วินาที** (หรือ **5 นาที** เมื่อรอเติมกระดาษ/ปิดฝา)
- **Battery Optimization Guidance:** ประกาศ `REQUEST_IGNORE_BATTERY_OPTIMIZATIONS`, ตรวจ `isIgnoringBatteryOptimizations`, และแสดงปุ่มตั้งค่าแบตเบื้องหลังแบบไม่จำกัด

### 3. ศูนย์บำรุงรักษาเครื่องพิมพ์หลายโปรโตคอล & ความปลอดภัยหัวพิมพ์
- **รองรับ `IVEC_XML` (`cmdtocanonij3`), `BJL_CLASSIC` (`cmdtocanonij2`), `EPSON_REMOTE` (`REMOTE1` + `@BDC ST2`), `HP_PJL`, และ `LASER_PJL`:** เลือกอัตโนมัติตามรุ่น/PID หรือเลือก manual override
- **แยกสิทธิ์คำสั่งตามความสามารถจริงของโปรโตคอล:**
  - `IVEC_XML` (`cmdtocanonij3`): รองรับ **อ่านสถานะ (`STATUS_REFRESH`)**, **Nozzle Check**, **Regular Cleaning**, และ **Deep Cleaning**; ส่วน **Roller Clean**, **Bottom Plate Clean**, และ **Quiet Mode ON/OFF** ถูกบล็อกอย่างชัดเจนบน `IVEC_XML` พร้อมปุ่มลัดเปิดคู่มือหน้าเครื่อง (**เลข 6** / **เลข 7**)
  - `BJL_CLASSIC` (`cmdtocanonij2`): รองรับครบทั้ง Nozzle Check, Regular/Deep Cleaning (`ALL`/`BLACK`/`COLOR`), Roller Clean, Bottom Plate Clean, และ Quiet Mode ON/OFF
  - `EPSON_REMOTE` (Epson EcoTank / L-Series): รองรับ **อ่านสถานะ (`@BDC ST2`)**, **Nozzle Check**, และ **ล้างหัวพิมพ์ปกติ (ทุกสี)** พร้อมคู่มือกดปุ่ม Stop + Power, ไฟเตือนกระดาษ/ซับหมึก (`E-11`), และข้อควรระวัง **Power Cleaning** (พัก 12 ชม.)
  - `HP_PJL` & `LASER_PJL` (HP LaserJet Pro M12a / Fuji Xerox P115b / Brother Laser / HP 107a / Samsung / PCL 5e): รองรับ **อ่านสถานะเครื่องและโทนเนอร์ (`@PJL INFO STATUS`)** และปิดคำสั่งล้างหัวพิมพ์/ซับหมึกทั้งหมด พร้อมคู่มือไฟ LED / แก้กระดาษติด / รีเซ็ตดรัม / ตลับผงหมึกเฉพาะรุ่น
- **Hard 10-Minute Deep Clean Cooldown + Verification Tracking:** บันทึกเวลาทันทีที่ส่งคำสั่งลง USB (`markDeepCleanDispatched`) แยกตาม `deviceKey`, บล็อกทั้งใน `PrintJobForegroundService` และ `MaintenanceScreen` (ล็อกปุ่ม + dialog พร้อมนับถอยหลัง `MM:SS`), เตือนเมื่อล้างเกิน 2 ครั้งใน 24 ชม., และแสดงสถานะการยืนยันในประวัติ
- **Live Telemetry & Physical Guide:** แปล `CIR:` / `CTK:`, Support Code (`1000`–`B200`), ไบต์สถานะ **Epson `@BDC ST2` (`ST`/`ER`/`WR`/`INK`)**, และโค้ด PJL (`10001`–`50xxx`) พร้อมคู่มือหน้าเครื่องครบ **เลข 1–11** (G2010/LCD), **นับไฟ 1–8** (G2000), **A/H/Y/U/L** (MP287), **Epson L3210/L120/L220 Stop+Power / 003 / E-11**, และคู่มือเลเซอร์ **HP M12a**, **Fuji Xerox P115b**, **Brother Laser**, **HP 107a / Samsung**, **PCL 5e**

### 4. GitHub Releases Self-Update Hardening (ตั้งแต่ `v0.2.1`)
- เลือกเฉพาะ release asset ที่ตรงรูปแบบ `print-me-vX.Y.Z...-github.apk` (ปฏิเสธ `-debug`, `-unsigned`, `-offline` และต้องพบเพียง 1 ไฟล์เท่านั้น)
- **บังคับตรวจ SHA-256 (`<apkName>.sha256` / `SHA256SUMS.txt`)** และลิงก์ HTTPS ทุกขั้นตอน (ไม่มี checksum = ยกเลิกการติดตั้ง)
- **Pre-Install `PackageInfo` Verification:** ตรวจ `packageName` ตรงกัน, `versionCode > installed` (กัน downgrade), และ **signing certificate SHA-256 digest** ตรงกับแอปที่ติดตั้งอยู่ก่อนส่งให้ Android PackageInstaller
- ปิดกั้นการเรียกตรวจสอบอัปเดตทั้งแบบอัตโนมัติและกดมือด้วย `BuildConfig.SELF_UPDATE_ENABLED && AppUpdater.isSupported`

### 5. การออกแบบ UX/UI ใหม่ทั้งระบบ (`v0.2.2` – `v0.5.0`)
- **Fixed Brand Theme & Thai Readability (`PrintMeTheme`):** ใช้สีหลักแบรนด์ `#0B4F8C` แบบตายตัว (ปิด Dynamic Color), ปรับขนาดฟอนต์ภาษาไทยอ่านสบาย (`>= 16sp`), และมุมโค้ง `16dp`
- **Whole-App 3-Tab Structure & Everyday Language:** ลดศัพท์เทคนิคบนหน้าจอหลัก, ใช้ `PickVisualMedia` Photo Picker, เพิ่มกล้องในหน้าบัตรประชาชน, ซ่อนเมนูโปรไฟล์/Diagnostics ไว้ในแท็บ `ตั้งค่า` และเมนู `⋮`, Auto-return จากหน้าเลือกเครื่องเมื่อต่อสาย/อนุญาต USB สำเร็จ, และไม่โหลดตัวอย่างซ้ำเมื่อปรับจำนวนชุด/สี/โหมดเงียบ
- **`PrinterSelectorScreen` (USB OTG + Wi-Fi Placeholder):** เลือกเครื่องพิมพ์ USB OTG (จำ `selectedPrinterKey` ข้ามครั้ง) พร้อมแท็บ Wi-Fi ที่แจ้งสถานะชัดเจนโดย **ไม่เพิ่มสิทธิ์เครือข่ายใดๆ** (`offline` flavor ไร้สิทธิ์เน็ต 100%)
- **Visual `InkLevelBars` (`CIR` `%` + `CTK` / `@BDC INK` + `TONER`):** แสดงกราฟแท่งระดับหมึกแยกสี (`C`/`M`/`Y`/`K`/`BK`) และโทนเนอร์ (`TONER`) จากทั้ง `%` และข้อความสถานะ
- **Persisted Print Preferences:** จดจำค่า `paperSize`, `printMode`, `scaleMode`, `layoutMode`, `quietMode`, **per-printer `safeBottomMargin`**, และ `selectedPrinterKey` ใน `PrintMePreferences`

---

## สิ่งที่ยังต้องทดสอบบนเครื่องพิมพ์และมือถือจริง

1. **Golden USB Wire Captures (`usbmon` / Wireshark):** เทียบ byte stream จริงกับเครื่อง **MP287**, **G2000**, **G2010**, **Epson L3210/L120**, **Fuji Xerox P115b**, **Brother HL-L2320D / HL-1110**, **HP Laser 107a / Samsung ML-2165 / M2020**, และ **PCL 5e** รวมถึงทดสอบการพิมพ์จริง + สลับโหมด **Smart Install** + อ่าน `@PJL INFO STATUS` บน **HP LaserJet Pro M12a**
2. **BJL / PJL / Epson `@BDC ST2` Response Behavior:** ทดสอบว่าเครื่องรุ่นเก่า (`MP287`, `G2000`), **HP M12a**, **Fuji Xerox / Brother / Samsung / PCL 5e**, และ **Epson L-Series** ตอบกลับทาง Bulk-IN รวมถึงพฤติกรรมของ `awaitPrinterIdleAfterJob` และ `PrintService` การเลือกช่วงหน้า PDF จากแอปภายนอก
3. **USB OTG VBUS Power Drop:** ทดสอบพิมพ์เอกสารหลายสิบหน้าแบบปิดหน้าจอและล้างหัวพิมพ์บนมือถือจริง (โดยเฉพาะสาย OTG ไม่มีไฟเลี้ยงแยก)
4. **OEM Background Killers & Android 14/15/16 FGS Limits:** ทดสอบบน MIUI/HyperOS, ColorOS, FuntouchOS, OneUI เพื่อยืนยันว่าคิวไม่ถูก OS สังหารกลางงาน
5. **Physical Button & LCD/Blink Guide Confirmation:** ตรวจเช็กความตรงของเมนูหน้าเครื่องจริง (`เลข 1–11`, `กระพริบ 1–8`, `A/H/Y/U/L`, `Stop+Power / 003 / E-11` บน Epson L-Series, และ LED/Drum Reset บนเครื่องเลเซอร์ทุกรุ่น)

---

## แผนพัฒนา Phase 3 (เรียงตามลำดับความสำคัญ)

1. **Wi-Fi IPP Everywhere + AirPrint + eSCL:** พิมพ์และสแกนผ่าน Wi-Fi โดยตรง (mDNS + IPP PDF/PWG + eSCL)
2. **PWG-over-IVEC สำหรับเครื่อง Canon `NCCe` (`G2020` / `G3020` / `TS3400`):** พัฒนาและปลดล็อกหลังเก็บ wire capture (`CNCL_GetSendDataPWGRasterCommand`) บนเครื่องจริง
3. **Brother InkTank (`DCP-T420W` / `T520W` / `T720DW`) & Canon `LBP2900` / `LBP6030` (CAPT / UFR-II):** เก็บ wire capture และพัฒนาเอนโค้ดเดอร์เฉพาะตระกูลในเฟสถัดไป
4. **Flatbed USB Scanning (`pixma` protocol `0xdb20`..`0xd420`):** สแกนเอกสารจากเครื่อง All-in-One ผ่าน USB เส้นเดียวกัน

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
3. เมื่อแก้โค้ดเพิ่มฟีเจอร์แล้ว ให้ปรับ `versionCode` / `versionName` ใน `app/build.gradle.kts` ให้ตรงกับ tag จากนั้น `git tag v0.5.0 && git push --tags` — `.github/workflows/release.yml` จะตรวจสอบ tag เทียบ `versionName`, รัน tests, บิลด์, เซ็น, ตรวจ `aapt2` offline APK, และอัปโหลด APK + `.sha256` + `SHA256SUMS.txt` ขึ้น GitHub Releases

---

## การทดสอบและบิลด์ (Build & Verification)

```bash
# รัน JVM unit tests, Android unit tests (ทั้ง 2 flavor), Lint, และบิลด์ Debug + Release APKs
./gradlew :core:canon-bjl:test :app:testOfflineDebugUnitTest :app:testGithubDebugUnitTest :app:lintOfflineDebug :app:assembleOfflineDebug :app:assembleGithubDebug :app:assembleOfflineRelease :app:assembleGithubRelease
```

