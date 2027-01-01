<div align="center">

# ⚡ SmartTidy X (v2.0)

**100% Air-Gapped On-Device AI Photo/File Organizer, OCR Vault & Clone-Profile DND Manager for Android 14/15+**

[![Platform](https://img.shields.io/badge/Android-14%20%7C%2015%2B%20(arm64--v8a)-3DDC84.svg?logo=android&logoColor=white)](./README.en.md)
[![Language](https://img.shields.io/badge/Kotlin-2.0-7F52FF.svg?logo=kotlin&logoColor=white)](./build.gradle.kts)
[![Privacy](https://img.shields.io/badge/INTERNET_Permission-NONE_(100%25_Offline)-10b981.svg)](./app)

[简体中文](./README.md) · [English](./README.en.md)

</div>

---

## Why SmartTidy X?

Most "AI gallery & file cleaners" upload your sensitive ID cards, invoices, and screenshots to cloud servers. **SmartTidy X** removes `android.permission.INTERNET` completely at the Android Manifest level — making network exfiltration physically impossible while running three embedded on-device AI models locally on `arm64-v8a` Android 14/15+ devices (deeply tuned for OriginOS 5 / Snapdragon 8 Elite, and compatible with standard AOSP `Clone Profile` / `DocumentsProvider` APIs).

## ✨ Key Highlights

1. **🔒 Physically Air-Gapped On-Device AI (`0` Network Permissions)**
   - Ships embedded **On-Device OCR + QR/Barcode Detection + 400-Class Scene Classification** with zero Google Play Services dependency.
2. **🪪 Automated Document & Photo Vault + Two-Stage Deduplication**
   - Classifies ID cards, passports, driver licenses, bank cards, invoices, QR codes, documents, and long screenshots into structured local albums while leaving camera roll (`DCIM/Camera`) untouched.
   - Exact `SHA-256` duplicate cleanup + 64-bit perceptual `dHash` similarity grouping that preserves the highest-resolution original.
3. **🌙 Clone-Aware Granular Do-Not-Disturb (`User 0` vs `Clone Profile / User 999`)**
   - Distinguishes primary apps from cloned work/personal instances (`WeChat`, `QQ`, `DingTalk`, `Feishu`, `Slack`, etc.) at the `UserHandle / uid` layer — allowing notifications from your work clone while muting your personal account (or vice-versa), backed by a Quick Settings Tile.
4. **📱 Smart App Categorization & `DocumentsProvider` Instant Picker**
   - Organizes installed apps into 9 semantic folders and integrates directly into the Android system file picker sidebar with full offline OCR text search across images.

## 🛠️ Build From Source

```bash
gradle testDebugUnitTest assembleRelease
```
