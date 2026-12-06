# PrintMe (`print-me`)

แอปสั่งพิมพ์ Android แบบ Open-Source, ไร้โฆษณา, ไร้การติดตาม, พัฒนาด้วย Kotlin + Jetpack Compose สำหรับเครื่องพิมพ์ Canon PIXMA ที่ต่อผ่านสาย **USB OTG** โดยเฉพาะ (เน้น **MP287**, **G2000**, **G2010** และรุ่นใกล้เคียง)

> **ข้อจำกัดความรับผิดชอบ (Disclaimer):** โปรเจกต์อิสระแบบ Clean-Room (GPL-3.0-or-later) ไม่มีความเกี่ยวข้องหรือได้รับการรับรองจาก Canon Inc. หรือ NokoPrint LLC ชื่อทางการค้าทั้งหมดเป็นทรัพย์สินของเจ้าของสิทธิ์นั้นๆ

---

## เครื่องพิมพ์ที่รองรับ (USB OTG)

ใช้โปรโตคอล **IVEC XML + Canon BJRaster3 (`ESC (` + PackBits)** ที่ตรวจสอบไบต์ต่อไบต์จาก Gutenprint 5.3.4:

| รุ่น / ตระกูล | USB VID:PID | หมายเหตุ |
|---|---|---|
| **Canon PIXMA MP287 / MP280** | `04A9:1746` | 13-slot CMYK, `SetSilent=OFF`, `ESC (P` 6 ไบต์, `ESC (T`, 300/600 DPI สี & ขาวดำ |
| **Canon PIXMA G2000 / G2010** *(รวม G1000 / G1010 / G4000)* | `04A9:1795`, `183A`, `1796`, `1839` | 7-slot KCMY, `ESC (P` 9 ไบต์ (`0xff`), `ESC (v`, มีโหมด **Safe Bottom Margin** เว้นขอบล่าง 20 มม. กันท้ายหน้าขาด |
| **รุ่นพี่น้อง BJRaster3** | หลายรุ่น | `iP2700 / iP2770`, `MP250 / MP258`, `MP230 / MP237`, `MP495`, `MG2400 / MG2500 / MG2570S`, `MG2900 / MG3000 / E460 / E470`, `E3100 / TS3100` |

---

## ฟีเจอร์หลัก (Phase 1)

- **Dual Entry-Point:**
  - เปิดแอปเลือก **PDF**, **รูปภาพ**, หรือ **พิมพ์หน้าทดสอบ (Test Page)** พร้อมแถบวัดขอบล่าง 5–25 มม.
  - รับ **Share / Open With** จาก LINE, Gallery, Files, Chrome
  - ลงทะเบียนเป็น **Android System `PrintService`** (เปิดที่ *ตั้งค่า > การพิมพ์* เพื่อสั่งพิมพ์จากทุกแอปในเครื่อง)
- **Print Preview & Controls:** เลือกขนาดกระดาษ (`A4`, `Letter`, `4×6"`), คุณภาพ (`300 DPI` / `600 DPI`), สี/ขาวดำ, จำนวนชุด, ช่วงหน้า (`1-3, 5`), Fit/Fill, หมุน 90°, และ **Safe Bottom Margin**
- **ประหยัดแรม (Banded Streaming):** เรนเดอร์ทีละแถบ 256 บรรทัด ป้องกัน OOM แม้พิมพ์ 600 DPI หลายหน้า
- **USB Diagnostics:** แสดงค่า IEEE-1284 Device ID และ Interface เพื่อช่วยตรวจสอบ/ดีบักเครื่องพิมพ์รุ่นใหม่

---

## มี APK 2 รุ่นให้เลือกใช้ (Self-Update vs 100% Offline)

1. **`print-me-...-github.apk` (`github` flavor):**
   - มีปุ่ม **เช็กและอัปเดตเวอร์ชันใหม่จาก GitHub** ในตัวแอป (เช็ก GitHub Releases ล่าสุด, ตรวจ `.sha256`, ดาวน์โหลดและกดติดตั้งทับได้เลย)
   - ขอสิทธิ์เฉพาะ `INTERNET` และ `REQUEST_INSTALL_PACKAGES` เพิ่มเติม
2. **`print-me-...-offline.apk` (`offline` flavor):**
   - **ไม่มีสิทธิ์ `INTERNET` เลย (100% Offline)** และพร้อมสำหรับ F-Droid / Obtainium
   - ถ้าต้องการอัปเดตอัตโนมัติบนมือถือโดยแอปหลักไม่ต้องขอสิทธิ์เน็ต ให้ใช้แอป **[Obtainium](https://github.com/ImranR98/Obtainium)** เพิ่มลิงก์ GitHub Repo ของคุณได้เลย

### วิธีตั้งค่า Release Signing Keystore บน GitHub Actions (สำคัญสำหรับการกดอัปเดตทับ)
Android อนุญาตให้ติดตั้ง APK เวอร์ชันใหม่อัปเดตทับตัวเดิมได้ **เฉพาะเมื่อเซ็นด้วย Keystore เดียวกันเท่านั้น** (รวมถึงการบิลด์จาก `release.yml`):
1. สร้าง Keystore 1 ครั้งบนเครื่องของคุณ (เก็บไฟล์ไว้เป็นความลับ ห้าม commit ลง git):
   ```bash
   keytool -genkeypair -v -keystore printme-release.jks -alias printme -keyalg RSA -keysize 2048 -validity 10000
   ```
2. แปลงเป็น Base64 แล้วใส่ใน GitHub Repository **Settings → Secrets and variables → Actions**:
   - `KEYSTORE_BASE64`
   - `KEYSTORE_PASSWORD`
   - `KEY_ALIAS` (`printme`)
   - `KEY_PASSWORD`
3. เมื่อแก้โค้ดเพิ่มฟีเจอร์แล้ว ให้เพิ่ม `versionCode` / `versionName` ใน `app/build.gradle.kts` จากนั้น `git tag v0.2.0 && git push --tags` — GitHub Actions (`.github/workflows/release.yml`) จะบิลด์ เซ็น และอัปโหลด APK + SHA-256 ขึ้น GitHub Releases ให้กดอัปเดตในแอปได้ทันที

---

## การทดสอบและบิลด์ (Build & Verification)

```bash
# รัน JVM unit tests (รวม Gutenprint header checks), Android unit tests, Lint, และสร้าง APK ทั้ง 2 รุ่น
./gradlew :core:canon-bjl:test :app:testOfflineDebugUnitTest :app:testGithubDebugUnitTest :app:lintOfflineDebug :app:assembleOfflineDebug :app:assembleGithubDebug
```
