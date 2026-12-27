<p align="center"><img src="docs/icon.svg" width="160" alt="Auto Cache Cleaner icon"></p>

<h1 align="center">Auto Cache Cleaner</h1>

<p align="center"><b>A botanical glass cache cleaner for Android:<br>Root, Shizuku or no root: one app.</b></p>

<p align="center">
  <img src="https://img.shields.io/badge/platform-Android%2011%2B-3DDC84?logo=android&logoColor=white" alt="Android 11+">
  <img src="https://img.shields.io/badge/Kotlin-1.9.24-7F52FF?logo=kotlin&logoColor=white" alt="Kotlin 1.9.24">
  <a href="https://github.com/djm94485-star/Auto-Cache-Cleaner/releases/latest"><img src="https://img.shields.io/github/v/release/djm94485-star/Auto-Cache-Cleaner" alt="Latest version"></a>
</p>

<p align="center">
  <a href="https://github.com/djm94485-star/Auto-Cache-Cleaner/releases/latest/download/AutoCacheCleaner.apk"><img src="https://img.shields.io/badge/DOWNLOAD-APK-6C74FF?style=for-the-badge&logo=android&logoColor=white" alt="Download APK"></a>
</p>

---

## 🌿 What is it?

An Android cache cleaner with a Kotlin interface and a Rust engine. It picks the best access it has.

| | Root | Shizuku | Normal |
|---|---|---|---|
| Clear app caches | per app, by timer | all apps, by timer | all apps, you confirm |
| Protect chosen apps | yes | no | no |
| Junk files and scanner | yes | yes | yes |

## 📦 Install

1. Download the APK from the latest release and install it (Android 11 or newer).
2. **Root:** give the app superuser access (KernelSU: Superuser tab), then reopen it.
3. **Shizuku:** start Shizuku, tap **Use Shizuku** in the app and allow it.
4. **Normal:** allow **All files access**.

## 🛠 Build

The workflow builds the Rust engine with the Android NDK, then the APK.

## 🚀 Auto release

Every push to `main` builds an APK and publishes it as a new release.

To let new versions install over old ones, add your own signing key in **Settings → Secrets and variables → Actions**:

| Secret | Value |
|---|---|
| `KEYSTORE_BASE64` | output of `base64 -w0 release.jks` |
| `KEYSTORE_PASSWORD` | keystore password |
| `KEY_ALIAS` | key alias |
| `KEY_PASSWORD` | key password |

Create a key once with `keytool -genkeypair -v -keystore release.jks -alias key -keyalg RSA -keysize 2048 -validity 10000` and keep it safe.

## 👤 Author

**Shahadat (SH4D)** · [@djm94485-star](https://github.com/djm94485-star)
