# PrintMe (`print-me`)

แอปสั่งพิมพ์ Android แบบ Open-Source, ไร้โฆษณา, ไร้การติดตาม, พัฒนาด้วย Kotlin + Jetpack Compose สำหรับเครื่องพิมพ์ Canon PIXMA ที่ต่อผ่านสาย **USB OTG** โดยเฉพาะ (เน้น **MP287**, **G2000**, **G2010** และรุ่นใกล้เคียง)

> **ข้อจำกัดความรับผิดชอบ (Disclaimer):** โปรเจกต์อิสระแบบ Clean-Room (GPL-3.0-or-later) ไม่มีความเกี่ยวข้องหรือได้รับการรับรองจาก Canon Inc. หรือ NokoPrint LLC ชื่อทางการค้าทั้งหมดเป็นทรัพย์สินของเจ้าของสิทธิ์นั้นๆ

---

## เครื่องพิมพ์ที่รองรับ (USB OTG)

ใช้โปรโตคอล **IVEC XML + Canon BJRaster3 (`ESC (` + PackBits)** ที่ตรวจสอบไบต์ต่อไบต์จาก Gutenprint 5.3.4 และโปรโตคอลบำรุงรักษา 2 ยุค (`IVEC XML` + `Canon BJL`):

| รุ่น / ตระกูล | USB VID:PID | หมายเหตุ |
|---|---|---|
| **Canon PIXMA MP287 / MP280** | `04A9:1746` | 13-slot CMYK, `SetSilent=ON/OFF`, `ESC (P` 6 ไบต์, `ESC (T`, 300/600 DPI สี & ขาวดำ, บำรุงรักษาแบบ `BJL_CLASSIC` |
| **Canon PIXMA G2000 / G2010** *(รวม G1000 / G1010 / G4000)* | `04A9:1795`, `183A`, `1796`, `1839` | 7-slot KCMY, `ESC (P` 9 ไบต์ (`0xff`), `ESC (v`, **Safe Bottom Margin** เว้นขอบล่าง 20 มม., `G2010/G1010` ใช้ `IVEC_XML`, `G2000/G1000` ใช้ `BJL_CLASSIC` |
| **รุ่นพี่น้อง BJRaster3** | หลายรุ่น | `iP2700 / iP2770`, `MP250 / MP258`, `MP230 / MP237`, `MP495`, `MG2400 / MG2500 / MG2570S`, `MG2900 / MG3000 / E460 / E470`, `E3100 / TS3100` |

---

## ฟีเจอร์หลัก (Phase 1 & Phase 2 — `v0.2.0`)

### 1. การพิมพ์เอกสาร & ระบบจัดการหน้ากระดาษ
- **Dual Entry-Point:**
  - เปิดแอปเลือก **PDF**, **รูปภาพ**, **ถ่ายเอกสารบัตรประชาชน**, หรือ **พิมพ์หน้าทดสอบ (Test Page)** พร้อมแถบวัดขอบล่าง 5–25 มม.
  - รับ **Share / Open With** (`ACTION_SEND`, `ACTION_VIEW`, และ `ACTION_SEND_MULTIPLE` สำหรับแชร์ภาพหน้า-หลังบัตรประชาชน) จาก LINE, Gallery, Files, Chrome
  - ลงทะเบียนเป็น **Android System `PrintService`** (เปิดที่ *ตั้งค่า > การพิมพ์* เพื่อสั่งพิมพ์จากทุกแอปในเครื่อง)
- **ID Card Copy (ถ่ายเอกสารบัตรประชาชน หน้า-หลัง ลง A4):** จัดวางขนาดมาตรฐาน `85.6 × 54 มม.` (เลือก `100%` หรือ `120% ขยายอ่านง่าย`) พร้อมมุมตัด (crop marks) และ **โหมดถ่ายเอกสารขาวดำคมชัด**
- **2-Up Page Layout (`TWO_UP`):** พิมพ์เอกสาร PDF 2 หน้าต่อกระดาษ 1 แผ่นเพื่อประหยัดกระดาษ
- **Quiet Mode (`SetSilent`):** ลดเสียงกลไกและป้อนกระดาษเบาลง ทั้งแบบต่อชิ้นงานใน Preview และสั่งเปิด/ปิดถาวรบนเครื่องพิมพ์
- **Print Preview & Controls:** เลือกขนาดกระดาษ (`A4`, `Letter`, `4×6"`), คุณภาพ (`300 DPI` / `600 DPI`), สี/ขาวดำ, จำนวนชุด, ช่วงหน้า (`1-3, 5`), Fit/Fill, หมุน 90°, และ **Safe Bottom Margin**
- **ประหยัดแรม (Banded Streaming):** เรนเดอร์ทีละแถบ 256 บรรทัด ป้องกัน OOM แม้พิมพ์ 600 DPI หลายหน้า

### 2. พิมพ์ปิดจอ & คิวงานเบื้องหลัง (Screen-Off Printing + FIFO Queue)
- **`PARTIAL_WAKE_LOCK` + `UsbSessionLock`:** ถือ WakeLock ระหว่างส่งงานทั้งในแอปและ `PrintMeService` พร้อมล็อก session ป้องกัน `onResume()` หรือ `UsbPrinterMonitor` ไป `claimInterface` เตะงานที่กำลังพิมพ์อยู่หลุด
- **`SpoolManager` (`cacheDir/spool/`):** คัดลอกไฟล์ `content://` ลงพื้นที่ชั่วคราวทันทีตอนเข้าคิว ป้องกันสิทธิ์ URI หมดอายุเมื่อปิดหน้าจอหรือสลับแอป
- **FIFO Multi-Job Queue & Dual Channels:** กด **"เพิ่มเข้าคิวพิมพ์"** ต่อเนื่องได้ทันทีโดยไม่ยกเลิกงานปัจจุบัน ยกเลิกรายงานหรือล้างคิวได้ พร้อมช่องแจ้งเตือนแยกเมื่อพิมพ์จบหรือกระดาษหมดตอนหน้าจอดับ
- **Battery Optimization Guidance:** ตรวจสถานะ `isIgnoringBatteryOptimizations` และแสดงปุ่มทางลัดตั้งค่าใช้แบตเบื้องหลังแบบไม่จำกัด

### 3. ศูนย์บำรุงรักษาเครื่องพิมพ์ 2 โปรโตคอล (Dual-Protocol Maintenance Suite)
- **รองรับทั้ง `IVEC XML` (`cmdtocanonij3`) และ `Canon BJL` (`cmdtocanonij2`):** เลือกอัตโนมัติตามรุ่น/PID หรือสลับ manual override ได้ทันที
- **ชุดคำสั่งครบวงจร:** พิมพ์ลายเช็กหัวพิมพ์ (`Nozzle Check`), ล้างหัวพิมพ์ปกติ (~65 วิ), ล้างหัวพิมพ์ขั้นลึก (~150 วิ แยกกลุ่มหมึก `ทุกสี` / `เฉพาะดำ` / `เฉพาะสี`), ล้างลูกยางดึงกระดาษ, เช็ดคราบหมึกแผ่นรอง, และเปิด/ปิดโหมดพิมพ์เงียบ
- **Live Telemetry & Safety:** อ่านระดับหมึก (`CIR:` / `CTK:`) และแปล Support Code (`1000`, `1200`, `1300`, `1688`, `1700`, `5B00`, `B200` ฯลฯ) พร้อมตัวนับถอยหลัง **พักหัวพิมพ์ 10 นาที** หลัง Deep Clean, แจ้งเตือนเมื่อสั่งเกิน 2 ครั้งใน 24 ชม., และ **คู่มือกดปุ่มหน้าเครื่อง / นับไฟกระพริบ / โค้ดจอ LCD** ในตัวแอป
- **Persistent History & Diagnostics:** บันทึกประวัติงานพิมพ์และการบำรุงรักษาล่าสุด 25 รายการ และแสดงโปรโตคอล + สถานะ telemetry ล่าสุดใน USB Diagnostics

### 4. GitHub Releases Self-Update (`v0.2.0+`)
- รองรับ 2 APK flavors แยกสิทธิ์ขาดจากกัน, fallback ค้นหา `/releases?per_page=5` เมื่อ `/latest` เป็น 404, ตรวจ `.sha256` และ `SHA256SUMS.txt`, ตัด suffix `-github`/`-offline`/`-debug` ตอนเทียบเวอร์ชัน, แสดงขนาดไฟล์ MB + วันที่เผยแพร่, และเช็กอัปเดตอัตโนมัติทุก 12 ชม. พร้อมแบนเนอร์แจ้งเตือนบนหน้าหลัก

> อ่านรายละเอียดสถาปัตยกรรมเชิงลึก ข้อจำกัดฮาร์ดแวร์ และ Audit Checklist ได้ที่ [docs/PHASE2_ARCHITECTURE_AND_AUDIT.md](docs/PHASE2_ARCHITECTURE_AND_AUDIT.md)

---

## มี APK 2 รุ่นให้เลือกใช้ (Self-Update vs 100% Offline)

1. **`print-me-...-github.apk` (`github` flavor):**
   - มีปุ่ม **เช็กและอัปเดตเวอร์ชันใหม่จาก GitHub** ในตัวแอป (เช็ก GitHub Releases ล่าสุด, ตรวจ `.sha256` / `SHA256SUMS.txt`, ดาวน์โหลดและกดติดตั้งทับได้เลย)
   - ขอสิทธิ์เฉพาะ `INTERNET` และ `REQUEST_INSTALL_PACKAGES` เพิ่มเติม (ใน `app/src/github/AndroidManifest.xml`)
2. **`print-me-...-offline.apk` (`offline` flavor):**
   - **ไม่มีสิทธิ์ `INTERNET` เลย (100% Offline)** และพร้อมสำหรับ F-Droid / Obtainium
   - ถ้าต้องการอัปเดตอัตโนมัติบนมือถือโดยแอปหลักไม่ต้องขอสิทธิ์เน็ต ให้ใช้แอป **[Obtainium](https://github.com/ImranR98/Obtainium)** เพิ่มลิงก์ GitHub Repo ของคุณได้เลย

### วิธีตั้งค่า Release Signing Keystore บน GitHub Actions (สำคัญสำหรับการกดอัปเดตทับ)
Android อนุญาตให้ติดตั้ง APK เวอร์ชันใหม่อัปเดตทับตัวเดิมได้ **เฉพาะเมื่อเซ็นด้วย Keystore เดียวกันเท่านั้น** (รวมถึงการบิลด์จาก `.github/workflows/release.yml`):
1. สร้าง Keystore 1 ครั้งบนเครื่องของคุณ (เก็บไฟล์ไว้เป็นความลับ ห้าม commit ลง git):
   ```bash
   keytool -genkeypair -v -keystore printme-release.jks -alias printme -keyalg RSA -keysize 2048 -validity 10000
   ```
2. แปลงเป็น Base64 แล้วใส่ใน GitHub Repository **Settings → Secrets and variables → Actions**:
   - `KEYSTORE_BASE64`
   - `KEYSTORE_PASSWORD`
   - `KEY_ALIAS` (`printme`)
   - `KEY_PASSWORD`
3. เมื่อแก้โค้ดเพิ่มฟีเจอร์แล้ว ให้เพิ่ม `versionCode` / `versionName` ใน `app/build.gradle.kts` จากนั้น `git tag v0.2.0 && git push --tags` — GitHub Actions (`.github/workflows/release.yml`) จะรัน unit tests, บิลด์, เซ็น และอัปโหลด APK + `.sha256` + `SHA256SUMS.txt` ขึ้น GitHub Releases ให้กดอัปเดตในแอปได้ทันที

---

## การทดสอบและบิลด์ (Build & Verification)

```bash
# รัน JVM unit tests (รวม Gutenprint header checks และ Maintenance wire tests), Android unit tests, Lint, และสร้าง APK ทั้ง 2 รุ่น
./gradlew :core:canon-bjl:test :app:testOfflineDebugUnitTest :app:testGithubDebugUnitTest :app:lintOfflineDebug :app:assembleOfflineDebug :app:assembleGithubDebug
```

