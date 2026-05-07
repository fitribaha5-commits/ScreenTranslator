# 🌐 Screen Translator (EN → TH)

แอป Android แปลข้อความภาษาอังกฤษบนหน้าจอเป็นภาษาไทยแบบ real-time  
ใช้ OCR (ML Kit) จับข้อความจากหน้าจอ แล้วแปลผ่าน Google Translate (ฟรี)

## ✨ ฟีเจอร์

- 📸 จับภาพหน้าจอด้วย MediaProjection (ไม่ต้อง root)
- 🔤 OCR อ่านข้อความด้วย Google ML Kit (ออฟไลน์ได้)
- 🌍 แปล EN→TH ผ่าน Google Translate (ฟรี)
- 💬 แสดงคำแปล overlay ทับตำแหน่งเดิม
- 🔘 ปุ่มลอยบนหน้าจอ ลากย้ายได้
- รองรับ Android 10+ (API 29+)

---

## 🚀 วิธี Build APK ผ่าน GitHub Actions

### ขั้นตอนที่ 1: สร้าง Repo บน GitHub

```bash
git init
git add .
git commit -m "Initial commit"
git remote add origin https://github.com/YOUR_USERNAME/ScreenTranslator.git
git push -u origin main
```

### ขั้นตอนที่ 2: ต้องทำก่อน push — ดาวน์โหลด gradle-wrapper.jar

**บน Windows (PowerShell):**
```powershell
Invoke-WebRequest -Uri "https://github.com/gradle/gradle/raw/v8.4.0/gradle/wrapper/gradle-wrapper.jar" -OutFile "gradle/wrapper/gradle-wrapper.jar"
```

**บน Mac/Linux:**
```bash
curl -L "https://github.com/gradle/gradle/raw/v8.4.0/gradle/wrapper/gradle-wrapper.jar" -o gradle/wrapper/gradle-wrapper.jar
```

**บน Termux:**
```bash
curl -L "https://github.com/gradle/gradle/raw/v8.4.0/gradle/wrapper/gradle-wrapper.jar" -o gradle/wrapper/gradle-wrapper.jar
```

### ขั้นตอนที่ 3: Push และรอ Build

1. Push ขึ้น GitHub
2. ไปที่ tab **Actions** ใน Repo
3. รอ workflow `Build APK` ทำงาน (~5 นาที)
4. โหลด APK จาก **Releases** หรือ **Artifacts**

---

## 📱 วิธีใช้งาน

1. ติดตั้ง APK (ต้องเปิด "Unknown Sources" ก่อน)
2. เปิดแอป → กด **"เริ่มใช้งาน"**
3. อนุญาตสิทธิ์:
   - ✅ แสดงทับแอปอื่น (Overlay)
   - ✅ จับภาพหน้าจอ (MediaProjection)
4. ปุ่ม **"แปล"** สีน้ำเงินจะลอยบนหน้าจอ
5. เปิดเกม → กดปุ่มแปลเมื่อต้องการ
6. **แตะหน้าจอ** เพื่อล้างคำแปล

---

## 🔧 Technical Stack

| Component | Technology |
|-----------|-----------|
| OCR | Google ML Kit Text Recognition |
| Translation | Google Translate (unofficial free endpoint) |
| Screen Capture | MediaProjection API |
| Overlay | WindowManager TYPE_APPLICATION_OVERLAY |
| Language | Kotlin |
| Min SDK | API 29 (Android 10) |

---

## ⚠️ หมายเหตุ

- Google Translate unofficial endpoint อาจถูก rate limit ถ้าใช้มาก
- OCR แม่นยำกว่ากับข้อความที่ชัดและคอนทราสต์สูง
- บางเกมอาจ blur หน้าจอเมื่อ capture (ป้องกัน screenshot)
