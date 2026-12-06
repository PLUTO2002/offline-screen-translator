# คู่มือการติดตั้งและใช้งาน Offline Screen Translator (`com.offline.translator`)

## 1. ขั้นตอน Build APK ผ่าน GitHub Actions (บนมือถือ vivo V50 Lite)
1. แตกไฟล์ `OfflineScreenTranslator_ReadyForGitHub.zip`
2. เปิด Chrome เข้าเว็บ github.com (เลือก **เว็บไซต์เวอร์ชันเดสก์ท็อป**) สร้าง Repository ใหม่
3. อัปโหลดไฟล์และโฟลเดอร์ทั้งหมดภายใน `OfflineScreenTranslator/` ขึ้น Repository (รวมถึง `.github/workflows/build_apk.yml`)
4. เข้าแท็บ **Actions** รอ Build เสร็จ (เครื่องหมายถูกสีเขียว) แล้วดาวน์โหลด Artifact ชื่อ **`OfflineScreenTranslator`**
5. แตกไฟล์ที่โหลดมา จะได้ **`OfflineScreenTranslator.apk`** กดติดตั้งบน vivo V50 Lite ได้ทันที
