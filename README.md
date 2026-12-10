# PrintMe (`print-me`)

แอปสั่งพิมพ์ Android แบบ Open-Source, ไร้โฆษณา, ไร้การติดตาม, พัฒนาด้วย Kotlin + Jetpack Compose สำหรับเครื่องพิมพ์ **Canon PIXMA** (BJRaster3 & PWG-over-IVEC), **Canon Laser Shot** (CAPT Hi-SCoA), **HP Ink Tank / Smart Tank** (PCL3GUI2 + Mode 10), **Brother InkTank** (BRJPC & PWG Raster), **Epson EcoTank / L-Series** (ESC/P-R), **Fuji Xerox / Brother Laser** (`brlaser` PJL+`1030m`), **HP Laser 107a / Samsung** (QPDL/SPL), **HP LaserJet Pro** (ZjStream / JBIG1), และ **เครื่องพิมพ์เลเซอร์ PCL 5e** ที่ต่อผ่านสาย **USB OTG** โดยเฉพาะ

> **ข้อจำกัดความรับผิดชอบ (Disclaimer):** โปรเจกต์อิสระแบบ Clean-Room (GPL-3.0-or-later) ไม่มีความเกี่ยวข้องหรือได้รับการรับรองจาก Canon Inc., Seiko Epson Corp., HP Inc., Brother Industries, Samsung Electronics, FUJIFILM Business Innovation, Kyocera, Ricoh หรือ NokoPrint LLC ชื่อทางการค้าทั้งหมดเป็นทรัพย์สินของเจ้าของสิทธิ์นั้นๆ

---

## เครื่องพิมพ์ที่รองรับและขอบเขตใน `v0.9.0` (USB OTG)

ใช้โปรโตคอล **IVEC XML + Canon BJRaster3 (`ESC (` + PackBits)** สำหรับ Canon PIXMA รุ่นคลาสสิก, **PWG-over-IVEC (`IVEC V2` + `RaS2`)** สำหรับ Canon NCCe รุ่นใหม่, **Canon CAPT + Hi-SCoA** สำหรับ Canon Laser Shot LBP2900–LBP6000, **HP PCL3GUI2 (`CRD Format 6` + Mode 10 Bert + Embedded PML)** สำหรับ HP Ink Tank 315/310/415/115 & Smart Tank, **Brother InkTank BRJPC (JPEG-in-`'G'`)** และ **PWG Raster (`RaS2`)**, **ESC/P-R (`REMOTE1` + `setq`/`setj`/`dsnd` PackBits RGB3) + `@BDC ST2`** สำหรับ Epson L-Series/EcoTank, **Zenographics ZjStream (`-z2 -P -L0`) + ITU-T T.82 JBIG1** สำหรับ HP M12a/P1102, **`brlaser` (`@PJL` + Mode `1030m`)** สำหรับ Fuji Xerox P115b & Brother Laser, **QPDL v2 + Compression `0x11` (SpliX)** สำหรับ HP Laser 107a / Samsung SPL, และ **PCL 5e (`ESC *b2M` TIFF PackBits)** สำหรับเลเซอร์สำนักงาน:

| รุ่น / ตระกูล | USB VID:PID | หมายเหตุ |
|---|---|---|
| **Canon PIXMA MP287 / MP280** | `04A9:1746` | 13-slot CMYK, `SetSilent=ON/OFF`, `ESC (P` 6 ไบต์, `ESC (T`, 300/600 DPI สี & ขาวดำ, บำรุงรักษาแบบ `BJL_CLASSIC` |
| **Canon PIXMA G2000 / G2010 / G3000 / G3010** *(รวม G1000 / G1010 / G4000 / G4010)* | `04A9:1794`, `1795`, `1796`, `181D`, `1839`, `183A`, `183B`, `183D` | 7-slot KCMY, `ESC (P` 9 ไบต์ (`0xff`), `ESC (v`, **Safe Bottom Margin** เว้นขอบล่าง 20 มม., `G1010/G2010/G3010/G4010` ใช้ `IVEC_XML`, `G1000/G2000/G3000/G4000` ใช้ `BJL_CLASSIC` |
| **Canon PIXMA `NCCe` (ปลดล็อก PWG-over-IVEC!)** *(G1020 / G2020 / G3020 / G2060 / G3060 / G2070 / G3070 / TS3300 / TS3400 / TR4500)* | `04A9:18A2`–`18F5` (`CANON_IVEC_NCCE_PIDS`) | สตรีม **24-bit sRGB PWG Raster (`RaS2`) ใน IVEC V2 XML (`jobID=00000002`)** 300/600 DPI สี/ขาวดำ, บำรุงรักษา **`IVEC_XML_V2`** (Nozzle Check, Cleaning, Deep Clean, Roller Clean, Bottom Plate Clean) + คู่มือ `GI-71` / `MC-G02` / `MC-G04` |
| **Canon Laser Shot CAPT** *(LBP2900 / LBP2900B / LBP3000 / LBP3010 / LBP3018 / LBP3050 / LBP3100 / LBP6000 / LBP6018)* | `04A9:2676`, `266A`, `26DA`, `26DB`, `271A` | เลเซอร์ขาวดำ (**Canon 303 / 312 / 325**), โปรโตคอล **CAPT Hi-SCoA** แบบโต้ตอบ 2 ทาง (600 DPI + Tonersave 300 DPI), สถานะ **`CHKXSTATUS`/`CHKSTATUS`** + คู่มือ LED / Paper Jam *(รุ่น UFR-II LT แบบปิด เช่น LBP6020 / LBP6030 / LBP6230 ถูกบล็อกแจ้งเตือนอย่างปลอดภัย)* |
| **รุ่นพี่น้อง BJRaster3** | หลายรุ่น | `iP2700 / iP2770`, `MP250 / MP258`, `MP230 / MP237`, `MP495`, `MG2400 / MG2500 / MG2570S`, `MG2900 / MG3000 / E460 / E470`, `E3100 / TS3100` (`0x1827`/`0x1828`) |
| **HP Ink Tank 315 / 310 / 415 / 115 & Smart Tank** *(310 / 315 / 319 / 410 / 415 / 419 / 110 / 115 / Smart Tank 500 / 510 / 515 / 530 / 610 / DeskJet GT 5810 / 5820)* | `03F0:1053`, `1353`, `1453`, `1954`, `1B54`, `2A54`, `2B54`, `ED11`, `EE11` | แทงก์หมึก **HP GT51 / GT53 + GT52 (CMYK)**, สตรีม **PCL3GUI2 (`CRD Format 6` 600 DPI Normal/Best + Mode 10 Bert สี/ขาวดำ `GrayscaleSeq K-Only`)**, เว้นขอบล่างปลอดภัย 14.5–20 มม., อ่านสถานะ **HP PJL**, และสั่งล้างหัวพิมพ์ปกติ/ขั้นลึกผ่าน **Embedded PML (`HP_PCL3GUI_PML`)** + คู่มือปุ่มกด / รหัส `E3`/`E4`/`P`/`A` |
| **Brother InkTank (รุ่น 1/1.5 — BRJPC)** *(DCP-T300 / DCP-T500W / DCP-T700W / MFC-T800W / DCP-T310 / DCP-T510W / DCP-T710W / MFC-T810W / MFC-T910DW)* | `04F9:0393`–`0396`, `040E`–`0413` | แทงก์หมึก **BT6000BK / BTD60BK + BT5000C/M/Y**, สตรีม **BRJPC (`@PJL ENTER LANGUAGE=BRJPC`, baseline 4:2:2 JPEG-in-`'G'` 300/600 DPI สี/ขาวดำ)**, อ่านสถานะ **Brother PJL** + คู่มือ LCD `Menu -> Ink` / Error 46 |
| **Brother InkTank (รุ่น 2/3 — PWG Raster)** *(DCP-T220 / T230 / T420W / T430W / T520W / T530DW / T720DW / T820DW / T830DW / MFC-T920DW)* | `04F9:0465`–`046D`, `04D3`–`04D8` | แทงก์หมึก **BTD60BK + BT5000C/M/Y**, สตรีม **PWG Raster (`RaS2` 300/600 DPI สี/ขาวดำ, ขอบ 3 มม.)**, อ่านสถานะ **Brother PJL** + คู่มือปุ่มกด `T220/T420W` / LCD `T520W/T720DW` |
| **Epson EcoTank & L-Series (รุ่นขยาย)** *(L120 / L130 / L210 / L220 / L310 / L360 / L380 / L1210 / L3110 / L3210 / L3250 / L3550 / L4260 / L5290)* | `04B8:0873`, `08D1`, `1142`, `1143`, `1186`, `1188`–`118B`, `11B9`, `11C8` | แทงก์หมึก **Epson 003 / 664 (CMYK)**, สตรีม **ESC/P-R (360 DPI สี/ขาวดำ, มาตรฐาน/ละเอียดสูง, โหมดเงียบ `US`)**, อ่านสถานะ `@BDC ST2` และสั่ง **Nozzle Check / ล้างหัวพิมพ์ปกติ** ผ่าน **Epson Remote Mode (`REMOTE1`)** |
| **Fuji Xerox DocuPrint P115b / M115b / P225d** *(รวม P115w / M115w / M115z / P265dw / M225dw)* | `0550:*` (`HBP` / `XL2HB`) | เลเซอร์ขาวดำ (**CT202137 / CT202330**, ดรัม **CT351005 / CT351055**), สตรีม **`brlaser` (PJL + Mode `1030m` 600 DPI / EconoMode 300 DPI)**, อ่านสถานะ **PJL** และคู่มือรีเซ็ตดรัม/แก้กระดาษติด |
| **Brother Laser HL-L2320D / HL-1110 / HL-1210W / DCP-1510** *(รวม HL-L2360D / DCP-1610W / DCP-L2540DW / MFC-L2700D)* | `04F9:0033`–`03BC` (28 PIDs) | เลเซอร์ขาวดำ (**TN-1000 / TN-2360**, ดรัม **DR-1000 / DR-2355**), สตรีม **`brlaser` (PJL + Mode `1030m` 600 DPI / EconoMode 300 DPI)**, อ่านสถานะ **PJL**, คู่มือปุ่ม Go 3x / Duplex Jam / Drum Reset *(ไม่จับคู่ผิดกับ Brother InkTank `DCP-T*`)* |
| **HP Laser 107a / MFP 135a & Samsung ML-2165 / M2020** *(รวม 107w / 135w / M2070 / ML-1660 / ML-1670 / ML-1865 / SCX-3405)* | `03F0:E82A`–`F22A`, `04E8:326C`–`3469` | เลเซอร์ขาวดำ (**HP 107A W1107A / MLT-D101S / MLT-D111S**), สตรีม **QPDL v2 + Compression `0x11` (600 DPI / EconoMode 300 DPI)**, อ่านสถานะ **PJL** และคู่มือไฟ Status/Toner/Cancel |
| **HP LaserJet Pro M12a / M12w** *(รวม P1102 / P1102w / P1566 / P1606dn)* | `03F0:942A`, `952A`, `002A`, `032A`, `2B17`, `022A` | เลเซอร์ขาวดำ **HP 79A (CF279A)**, สตรีม **ZjStream `-z2` + JBIG1 (`Bpp=2, 600x600, MX=0`)** + EconoMode (300 DPI), สถานะ/ยกเลิกผ่าน **HP PJL**, รองรับปุ่มสลับ **HP Smart Install (CD-ROM -> Printer Class 7)** ในตัว |
| **เครื่องพิมพ์เลเซอร์ PCL 5e** *(HP LaserJet 1022 / 1320 / P2035 / P2055 / M402 / M404, Kyocera ECOSYS / FS-1020 / 1320, Ricoh SP 230/311, Fuji Xerox P255/P355, Brother HL-L5xxx)* | `03F0:1D17`/`2C17`/`5C17`, `0482:000E`–`069B`, `05CA:*` | เลเซอร์สำนักงานขาวดำมาตรฐาน **PCL 5e (`ESC *b2M` TIFF PackBits 300/600 DPI + `ESC *b{n}Y` blank skip)**, อ่านสถานะ **PJL**, คู่มือไฟสถานะ / Fuser Safety / Config Page |

---

## ฟีเจอร์หลัก (Phase 1, Phase 2, Multi-Brand Lasers, Phase 3 USB Protocols — `v0.9.0`)

### 1. การพิมพ์เอกสาร & ระบบจัดการหน้ากระดาษ
- **3-Tab Bottom Navigation (`พิมพ์` / `บำรุงรักษา` / `ตั้งค่า`):**
  - แท็บ **พิมพ์ (`HomeScreen`)** แบบ 1 หน้าจอไม่รก: การ์ดเครื่องพิมพ์+หมึก/โทนเนอร์แบบกระชับด้านบน (พร้อมปุ่มสลับ **HP Smart Install** เมื่อตรวจพบ), การ์ดเลือกงานหลัก (**PDF**, **รูปภาพ** ผ่าน Android Photo Picker, **ถ่ายเอกสารบัตรประชาชน**, **หน้าทดสอบ**), และแสดงเตือนแบตเตอรี่/ประวัติเฉพาะเมื่อมีข้อมูล
  - แท็บ **บำรุงรักษา (`MaintenanceScreen`)** พร้อมจุดแจ้งเตือนหมึก/ซับหมึก, ปุ่มดูแลหัวพิมพ์สำหรับ Canon BJRaster3 และ **Canon IVEC XML V2 (G2020/G3020/TS3400)**, ปุ่มล้างหัวพิมพ์ปกติ/ขั้นลึกผ่าน **Embedded PML (`HP_PCL3GUI_PML`)** + คู่มือปุ่มกด & รหัส `E3`/`E4`/`P`/`A` สำหรับ **HP Ink Tank 315 / Smart Tank**, ปุ่ม Nozzle Check / ล้างหัวพิมพ์ปกติ + คู่มือหมึก **Epson 003 / Power Cleaning** สำหรับ **Epson EcoTank / L-Series**, การ์ดอ่านสถานะ + คู่มือหน้าเครื่องสำหรับ **Brother InkTank (`BROTHER_PJL`)**, และหน้าข้อมูลโทนเนอร์ & สถานะ **CAPT / PJL (`CANON_CAPT_STATUS` / `HP_PJL` / `LASER_PJL`)** พร้อมคู่มือแยกตามตระกูลสำหรับ **Canon LBP2900/3000/6000**, **HP M12a**, **Fuji Xerox P115b**, **Brother Laser**, **HP 107a / Samsung**, และ **PCL 5e**
  - แท็บ **ตั้งค่า (`SettingsScreen`)** รวมเครื่องพิมพ์/โปรไฟล์รุ่น/Diagnostics (`IvecPwg`, `HpPcl3Gui2`, `BrotherInkjet`, `CanonCapt`, `UnsupportedUFRII`, `BrLaser`, `QPDL/SPL`, `PCL5e`), ค่าเริ่มต้นการพิมพ์, แบตเตอรี่เบื้องหลัง, `PrintService`, ประวัติงานพิมพ์ทั้งหมด (พร้อมปุ่มล้าง), และตัวอัปเดต GitHub
  - รับ **Share / Open With** (`ACTION_SEND`, `ACTION_VIEW`, และ `ACTION_SEND_MULTIPLE` สำหรับแชร์ภาพหน้า-หลังบัตรประชาชน) จาก LINE, Gallery, Files, Chrome และลงทะเบียนเป็น **Android System `PrintService`** *(พร้อมแปลง `PageRange` หน้าเลือกจาก Android system print dialog)*
- **ถ่ายเอกสารบัตรประชาชนหน้า–หลังลง A4:** ถ่ายจากกล้องหรือเลือกรูปที่มีอยู่ แอปจะตรวจขอบบัตรและแก้ภาพเอียง ให้ลากปรับทั้งสี่มุมและเลือกลดเงาในภาพก่อนจัดลง A4 การประมวลผลภาพทำบนเครื่อง เลือกพิมพ์ขนาดจริง `85.6 × 54 มม.` หรือขยายเป็น `120%` ได้ พร้อมเส้นช่วยตัดและโหมดขาวดำคมชัด
- **2-Up Page Layout (`TWO_UP`) & Quiet Mode (`SetSilent` / `Epson US`):** พิมพ์ 2 หน้าต่อ 1 แผ่น และลดเสียงกลไกเครื่องพิมพ์ (Canon และ Epson)
- **Interactive Print Preview (`PreviewScreen` + `PrintJobCalculator`):** ตัวอย่างขาวดำทันที 0ms (GPU `ColorFilter`), **Pinch-to-Zoom (1x–3x) / Pan / Double-Tap Zoom**, ปัดเปลี่ยนหน้า, แถบสลับเร็ว (`สี/ขาวดำ` + `- 1 ชุด +` ไม่โหลดภาพซ้ำ), ปุ่ม `"เฉพาะหน้านี้"`, debounce ช่วงหน้า, แคปชันอธิบายเส้นประขอบปลอดภัย, และปุ่ม `"พิมพ์เลย"` ทั้งในแถบล่างและใน `ModalBottomSheet`
- **ประหยัดแรม (Banded Streaming):** เรนเดอร์ทีละแถบ 256 บรรทัด ป้องกัน OOM แม้พิมพ์หลายหน้า (รวมสตรีม **PWG-over-IVEC** สำหรับ Canon NCCe, **Canon CAPT Hi-SCoA** สำหรับ LBP2900/3000/6000, **HP PCL3GUI2 Mode 10 (Bert)** สำหรับ HP Ink Tank 315 / Smart Tank, **Brother InkTank BRJPC & PWG Raster**, **JBIG1** สำหรับ HP ZjStream, **ESC/P-R PackBits RGB3** สำหรับ Epson, **`brlaser` Mode `1030m`** สำหรับ Fuji Xerox / Brother, **QPDL v2 Algo `0x11`** สำหรับ HP 107a / Samsung, และ **PCL 5e TIFF PackBits** สำหรับเลเซอร์สำนักงาน)

### 2. พิมพ์ปิดจอ & คิวงานเบื้องหลัง (Screen-Off Printing + Persisted Queue)
- **`PARTIAL_WAKE_LOCK` + `UsbSessionLock` + `PrinterTargetIdentity`:** ต่ออายุ WakeLock (`30` นาที) ต่อชิ้นงานและต่อหน้าทั้งใน `PrintJobForegroundService` และ `PrintMeService`, ล็อก USB session ป้องกัน probe ขัดจังหวะ, และจับคู่เครื่องพิมพ์ด้วย `resolveTargetDevice` (VID/PID + Serial/DeviceName ไม่ตกไปพิมพ์ข้ามรุ่น) พร้อม `UsbPrinterMonitor.requestRefresh()` แบบ single-thread IO
- **Atomic `SpoolManager` (`noBackupFilesDir/spool/`):** คัดลอก `content://` ลงพื้นที่ `noBackupFilesDir/spool` บน `Dispatchers.IO` ผ่าน `spoolSourceStrict` (ตรวจพื้นที่ว่าง >= 16 MB, ล้มเหลวแล้วโยน `SpoolException` ทันที ไม่ fallback กลับไปใช้ URI ชั่วคราว) และเก็บกวาดไฟล์ค้าง/โฟลเดอร์เก่า `cacheDir/spool` ตอนเปิดแอป
- **Persisted FIFO Queue & Per-Job Cancel:** บันทึกคิวลง `noBackupFilesDir/print_queue.json` แบบ atomic write (`QueuePersistence`), ใช้ `START_REDELIVER_INTENT` / `START_NOT_STICKY` + `stopSelfResult`, และแยก `jobCancelFlags` รายงานพร้อมปุ่มยกเลิกรายงาน/ล้างคิวและช่องแจ้งเตือนแยก (`printme_alerts`)
- **Non-Invasive Sync & Stall Deadline:** ใช้ `prepareForPrintJob` + `awaitPrinterIdleAfterJob` แทนการส่ง `softReset()` สุ่มสี่สุ่มห้า (พร้อมรอ `@PJL USTATUS` อย่างนุ่มนวลหลัง `@PJL EOJ`), และกำหนด stall deadline **90 วินาที** (หรือ **5 นาที** เมื่อรอเติมกระดาษ/ปิดฝา)
- **Battery Optimization Guidance:** ประกาศ `REQUEST_IGNORE_BATTERY_OPTIMIZATIONS`, ตรวจ `isIgnoringBatteryOptimizations`, และแสดงปุ่มตั้งค่าแบตเบื้องหลังแบบไม่จำกัด

### 3. ศูนย์บำรุงรักษาเครื่องพิมพ์หลายโปรโตคอล & ความปลอดภัยหัวพิมพ์
- **รองรับ `IVEC_XML_V2`, `IVEC_XML` (`cmdtocanonij3`), `BJL_CLASSIC` (`cmdtocanonij2`), `HP_PCL3GUI_PML`, `EPSON_REMOTE` (`REMOTE1` + `@BDC ST2`), `CANON_CAPT_STATUS`, `BROTHER_PJL`, `HP_PJL`, และ `LASER_PJL`:** เลือกอัตโนมัติตามรุ่น/PID หรือเลือก manual override
- **แยกสิทธิ์คำสั่งตามความสามารถจริงของโปรโตคอล:**
  - `IVEC_XML_V2` (`G1020/G2020/G3020/TS3400`): รองรับ **อ่านสถานะ (`STATUS_REFRESH`)**, **Nozzle Check**, **Regular/Deep Cleaning**, **Roller Clean (`roller`)**, และ **Bottom Plate Clean (`platen`)** ด้วย `jobID=00000002` และ `<vcn:host_environment>linux</vcn:host_environment>` (ปิด Quiet Mode บน USB)
  - `IVEC_XML` (`cmdtocanonij3`): รองรับ **อ่านสถานะ (`STATUS_REFRESH`)**, **Nozzle Check**, **Regular Cleaning**, และ **Deep Cleaning**; ส่วน **Roller Clean**, **Bottom Plate Clean**, และ **Quiet Mode ON/OFF** ถูกบล็อกอย่างชัดเจนบน `IVEC_XML` พร้อมปุ่มลัดเปิดคู่มือหน้าเครื่อง (**เลข 6** / **เลข 7**)
  - `BJL_CLASSIC` (`cmdtocanonij2`): รองรับครบทั้ง Nozzle Check, Regular/Deep Cleaning (`ALL`/`BLACK`/`COLOR`), Roller Clean, Bottom Plate Clean, และ Quiet Mode ON/OFF
  - `HP_PCL3GUI_PML` (HP Ink Tank 315 / 310 / 415 / 115 & Smart Tank): รองรับ **อ่านสถานะ PJL (`STATUS_REFRESH`)** และสั่ง **ล้างหัวพิมพ์ปกติ (`CLEAN_CLEAN=100`) / ขั้นลึก (`CLEAN_PRIME=200`)** ผ่าน Embedded PML (`OID 1.4.1.5.1.1`) พร้อมคู่มือกดปุ่ม **Start Copy Color ค้าง 3 วิ** / **Cancel ค้าง 3 วิ**, รหัส `E3`/`E4`/`P`/`A`, และข้อควรระวังสลักล็อกหัวพิมพ์สีน้ำเงิน
  - `EPSON_REMOTE` (Epson EcoTank / L-Series): รองรับ **อ่านสถานะ (`@BDC ST2`)**, **Nozzle Check**, และ **ล้างหัวพิมพ์ปกติ (ทุกสี)** พร้อมคู่มือกดปุ่ม Stop + Power, ไฟเตือนกระดาษ/ซับหมึก (`E-11`), และข้อควรระวัง **Power Cleaning** (พัก 12 ชม.)
  - `BROTHER_PJL` (Brother InkTank DCP-T300 / T500W / T420W / T520W / T720DW): รองรับ **อ่านสถานะเครื่อง (`@PJL INFO STATUS`)** และแนะนำวิธีเช็ก/ล้างหัวพิมพ์ผ่านหน้าเครื่อง (`Menu -> Ink` / ปุ่มลัด) พร้อมคำเตือน Purge/Ink Flush & Error 46
  - `CANON_CAPT_STATUS`, `HP_PJL` & `LASER_PJL` (Canon LBP2900–6000 / HP M12a / Fuji Xerox P115b / Brother Laser / HP 107a / Samsung / PCL 5e): รองรับ **อ่านสถานะเครื่องและโทนเนอร์ (`CHKXSTATUS` / `@PJL INFO STATUS`)** และปิดคำสั่งล้างหัวพิมพ์/ซับหมึกทั้งหมด พร้อมคู่มือไฟ LED / แก้กระดาษติด / รีเซ็ตดรัม / ตลับผงหมึกเฉพาะรุ่น
- **Hard 10-Minute Deep Clean Cooldown + Verification Tracking:** บันทึกเวลาทันทีที่ส่งคำสั่งลง USB (`markDeepCleanDispatched`) แยกตาม `deviceKey`, บล็อกทั้งใน `PrintJobForegroundService` และ `MaintenanceScreen` (ล็อกปุ่ม + dialog พร้อมนับถอยหลัง `MM:SS`), เตือนเมื่อล้างเกิน 2 ครั้งใน 24 ชม., และแสดงสถานะการยืนยันในประวัติ
- **Live Telemetry & Physical Guide:** แปล `CIR:` / `CTK:`, Support Code (`1000`–`B200`), ไบต์สถานะ **Epson `@BDC ST2` (`ST`/`ER`/`WR`/`INK`)**, **Canon CAPT `CHKXSTATUS`/`CHKSTATUS`**, และโค้ด PJL (`10001`–`50xxx` รวมตีความ `CODE=40000 SLEEP / STANDBY / PowerSave` เป็นพร้อมพิมพ์เพื่อกันการยกเลิกงานระหว่างรอเครื่องอุ่น) พร้อมคู่มือหน้าเครื่องครบ **G2020/G3020 (`GI-71`, `MC-G02`/`MC-G04`)**, **เลข 1–11** (G2010/G3010 LCD), **นับไฟ 1–8** (G2000/G3000), **A/H/Y/U/L** (MP287), **HP Ink Tank 315 (`GT51`/`GT53`/`GT52`, `E3`/`E4`/`P`/`A`)**, **Brother InkTank (`BT6000BK`/`BTD60BK`, Error 46)**, **Epson L3210/L120/L220 Stop+Power / 003 / E-11**, และคู่มือเลเซอร์ **Canon CAPT (303/312/325)**, **HP M12a**, **Fuji Xerox P115b**, **Brother Laser**, **HP 107a / Samsung**, **PCL 5e**

### 4. GitHub Releases Self-Update Hardening (ตั้งแต่ `v0.2.1`)
- เลือกเฉพาะ release asset ที่ตรงรูปแบบ `print-me-vX.Y.Z...-github.apk` (ปฏิเสธ `-debug`, `-unsigned`, `-offline` และต้องพบเพียง 1 ไฟล์เท่านั้น)
- **บังคับตรวจ SHA-256 (`<apkName>.sha256` / `SHA256SUMS.txt`)** และลิงก์ HTTPS ทุกขั้นตอน (ไม่มี checksum = ยกเลิกการติดตั้ง)
- **Pre-Install `PackageInfo` Verification:** ตรวจ `packageName` ตรงกัน, `versionCode > installed` (กัน downgrade), และ **signing certificate SHA-256 digest** ตรงกับแอปที่ติดตั้งอยู่ก่อนส่งให้ Android PackageInstaller
- ปิดกั้นการเรียกตรวจสอบอัปเดตทั้งแบบอัตโนมัติและกดมือด้วย `BuildConfig.SELF_UPDATE_ENABLED && AppUpdater.isSupported`

### 5. การออกแบบ UX/UI ใหม่ทั้งระบบ (`v0.7.0`)
- หน้าแรกเปิด PDF หรือรูปภาพได้ทันที พร้อมทางเข้าคู่มือเชื่อมต่อ USB และเครื่องมือพิมพ์บัตรหรือหน้าทดสอบ
- หน้าตัวอย่างแสดงเครื่องพิมพ์ที่เลือกและสรุปการตั้งค่าก่อนพิมพ์ ส่วนหน้าบัตรระบุชัดว่าต้องเพิ่มรูปด้านหน้าและสามารถเพิ่มด้านหลังได้
- หน้าเลือกเครื่องพิมพ์ บำรุงรักษา ตั้งค่า อัปเดต และตัวเลือกพิมพ์ของ Android จัดกลุ่มการทำงานตามลำดับการใช้งาน รองรับธีมสว่างและมืดด้วยสีหลักเขียวอมฟ้า
- **Whole-App 3-Tab Structure & Everyday Language:** ลดศัพท์เทคนิคบนหน้าจอหลัก, ใช้ `PickVisualMedia` Photo Picker, เพิ่มกล้องในหน้าบัตรประชาชน, ซ่อนเมนูโปรไฟล์/Diagnostics ไว้ในแท็บ `ตั้งค่า` และเมนู `⋮`, Auto-return จากหน้าเลือกเครื่องเมื่อต่อสาย/อนุญาต USB สำเร็จ, และไม่โหลดตัวอย่างซ้ำเมื่อปรับจำนวนชุด/สี/โหมดเงียบ
- **`PrinterSelectorScreen` (USB OTG + Wi-Fi Placeholder):** เลือกเครื่องพิมพ์ USB OTG (จำ `selectedPrinterKey` ข้ามครั้ง) พร้อมแท็บ Wi-Fi ที่แจ้งสถานะชัดเจนโดย **ไม่เพิ่มสิทธิ์เครือข่ายใดๆ** (`offline` flavor ไร้สิทธิ์เน็ต 100%)
- **Visual `InkLevelBars` (`CIR` `%` + `CTK` / `@BDC INK` + `TONER`):** แสดงกราฟแท่งระดับหมึกแยกสี (`C`/`M`/`Y`/`K`/`BK`) และโทนเนอร์ (`TONER`) จากทั้ง `%` และข้อความสถานะ
- **Persisted Print Preferences:** จดจำค่า `paperSize`, `printMode`, `scaleMode`, `layoutMode`, `quietMode`, **per-printer `safeBottomMargin`**, และ `selectedPrinterKey` ใน `PrintMePreferences`

---

## สิ่งที่ยังต้องทดสอบบนเครื่องพิมพ์และมือถือจริง

1. **Golden USB Wire Captures (`usbmon` / Wireshark):** เทียบ byte stream จริงกับเครื่อง **MP287**, **G2000 / G3000**, **G2010 / G3010**, **G2020 / G3020 / TS3400 (PWG-over-IVEC)**, **Canon LBP2900 / LBP3000 / LBP6000 (CAPT)**, **HP Ink Tank 315 / 310 / 415 / Smart Tank (PCL3GUI2 Mode 10 & PML)**, **Brother DCP-T500W / DCP-T420W / T520W**, **Epson L3210/L120**, **Fuji Xerox P115b**, **Brother HL-L2320D / HL-1110**, **HP Laser 107a / Samsung ML-2165 / M2020**, และ **PCL 5e** รวมถึงทดสอบการพิมพ์จริง + สลับโหมด **Smart Install** + อ่าน `@PJL INFO STATUS` บน **HP LaserJet Pro M12a**
2. **BJL / IVEC V2 / CAPT / PJL / PML / Epson `@BDC ST2` Response Behavior:** ทดสอบการตอบกลับทาง Bulk-IN จริงบน **Canon CAPT (`CHKXSTATUS`/split 6-byte reads)**, **IVEC V2 (`00000002`)**, รุ่นเก่า (`MP287`, `G2000`, `G3000`), **HP Ink Tank 315 (PJL + PML Clean)**, **Brother InkTank**, **HP M12a**, **Fuji Xerox / Brother / Samsung / PCL 5e**, และ **Epson L-Series** รวมถึงพฤติกรรมของ `awaitPrinterIdleAfterJob` และ `PrintService` การเลือกช่วงหน้า PDF จากแอปภายนอก
3. **USB OTG VBUS Power Drop:** ทดสอบพิมพ์เอกสารหลายสิบหน้าแบบปิดหน้าจอและล้างหัวพิมพ์บนมือถือจริง (โดยเฉพาะสาย OTG ไม่มีไฟเลี้ยงแยก)
4. **OEM Background Killers & Android 14/15/16 FGS Limits:** ทดสอบบน MIUI/HyperOS, ColorOS, FuntouchOS, OneUI เพื่อยืนยันว่าคิวไม่ถูก OS สังหารกลางงาน
5. **Physical Button & LCD/Blink Guide Confirmation:** ตรวจเช็กความตรงของเมนูหน้าเครื่องจริง (`เลข 1–11`, `กระพริบ 1–8`, `A/H/Y/U/L`, `Start Copy Color 3 วิ / E3 / E4` บน HP Ink Tank 315, `Stop+Power / 003 / E-11` บน Epson L-Series, และ LED/Drum Reset บนเครื่องเลเซอร์ทุกรุ่น)

---

## สถานะ Phase 3 (`v0.6.0`) และแผนพัฒนาถัดไป

1. **เสร็จสิ้นแล้วใน `v0.6.0`:**
   - ✅ **PWG-over-IVEC (`IVEC V2` + `RaS2`)** สำหรับ Canon `NCCe` (`G1020` / `G2020` / `G3020` / `G3060` / `TS3400`) + แก้ไข `G3000` / `G3010` PID & regex
   - ✅ **Brother InkTank (`BRJPC` สำหรับ `DCP-T300`/`T500W`/`T700W`/`T510W` และ `PWG Raster` สำหรับ `DCP-T220`/`T420W`/`T520W`/`T720DW`)**
   - ✅ **Canon Laser Shot CAPT Hi-SCoA (`LBP2900` / `LBP3000` / `LBP3010` / `LBP6000`)** + การ์ดป้องกันรุ่นปิด UFR-II LT (`LBP6020`/`LBP6030`/`LBP6230`)
2. **แผนพัฒนาถัดไป (Phase 3 Wi-Fi & Scanning):**
   - **Wi-Fi IPP Everywhere + AirPrint + eSCL:** พิมพ์และสแกนผ่าน Wi-Fi โดยตรง (mDNS + IPP PDF/PWG + eSCL)
   - **Flatbed USB Scanning (`pixma` protocol `0xdb20`..`0xd420`):** สแกนเอกสารจากเครื่อง All-in-One ผ่าน USB เส้นเดียวกัน
   - **Canon UFR-II LT (`LBP6030` / `LBP6020`):** อยู่ระหว่างศึกษาข้อมูลหลังยังไม่มีสเปก/ไดรเวอร์เปิดเผยสมบูรณ์เท่า CAPT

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
3. เมื่อออกรุ่นใหม่ ให้เพิ่ม `versionCode` และตั้ง `versionName` ใน `app/build.gradle.kts` ให้ตรงกับ tag ของรุ่นนั้น เช่น `git tag v0.9.0 && git push origin v0.9.0` จากนั้น `.github/workflows/release.yml` จะตรวจสอบเวอร์ชัน รันชุดทดสอบ บิลด์และเซ็น APK ตรวจสิทธิ์ของรุ่น Offline และอัปโหลดไฟล์พร้อม SHA-256 ไปยัง GitHub Releases

---

## การทดสอบและบิลด์ (Build & Verification)

```bash
# รัน JVM unit tests, Android unit tests (ทั้ง 2 flavor), Lint, และบิลด์ Debug + Release APKs
./gradlew :core:canon-bjl:test :app:testOfflineDebugUnitTest :app:testGithubDebugUnitTest :app:lintOfflineDebug :app:assembleOfflineDebug :app:assembleGithubDebug :app:assembleOfflineRelease :app:assembleGithubRelease
```

