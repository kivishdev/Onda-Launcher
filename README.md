# Onda Launcher

[![Release](https://img.shields.io/github/v/release/kivishdev/Onda-Launcher?label=latest&color=3b82f6)](https://github.com/kivishdev/Onda-Launcher/releases/latest)
[![License: MIT](https://img.shields.io/badge/License-MIT-green.svg)](LICENSE)
[![Rust Engine](https://img.shields.io/badge/Engine-Pure%20Rust%20%280%20deps%29-orange.svg)](rust_engine/Cargo.toml)

**A calm, open-source Android launcher built for speed, low RAM, and zero distractions — powered by a zero-dependency Rust engine and Jetpack Compose.**

Most minimalist launchers still drop frames when scrolling large app lists, quietly keep high-resolution icons and album art pinned in memory, or burn battery with polling loops. **Onda** strips away the clutter *and* fixes the runtime engineering underneath: physics, indexing, fuzzy search, and wave layout math run in native Rust over JNI, while the Kotlin/Compose shell obeys strict lifecycle, memory, and zero-idle-CPU discipline.

> **No ads. No analytics. No accounts. No overlay permission. No `QUERY_ALL_PACKAGES`.**

### Download

- **Latest Release:** [**Onda Launcher v1.0.6**](https://github.com/kivishdev/Onda-Launcher/releases/tag/v1.0.6)
- **APK:** [`Onda-Launcher-v1.0.6.apk`](https://github.com/kivishdev/Onda-Launcher/releases/download/v1.0.6/Onda-Launcher-v1.0.6.apk) (universal APK — includes `arm64-v8a`, `armeabi-v7a`, `x86_64`, and `x86`, R8 minified & obfuscated, signed with persistent release keystore)

---

## Why Onda Exists (The Value)

- **Built for real phones — including 2 GB RAM devices:** Icons are downscaled before caching (`34dp` / `56–96px` on low-RAM devices, `42dp` / `72–136px` otherwise) into a byte-capped `LruCache` (**3 MB** low-RAM / **8 MB** standard). Album art is downscaled to **`96×96 px`** (~36 KB) and immediately released when music pauses or Onda goes to the background.
- **0% idle CPU by design:** The `withFrameNanos` frame loop exits the instant springs settle. Equalizer bars, live call waves, and the 1-second call timer halt automatically on pause, stop, or `ACTION_SCREEN_OFF`.
- **Zero-jank threading model:** Heavy work never blocks the UI thread, and UI-thread animations never stall waiting on a Rust mutex during app re-indexing.
- **Privacy by architecture:** Notifications, live calls, and media controls are handled **100% locally in memory** inside `OndaMediaListenerService` (protected by `android.permission.BIND_NOTIFICATION_LISTENER_SERVICE`). Notification text is never saved, logged, or transmitted; `VISIBILITY_SECRET` entries are skipped, and `VISIBILITY_PRIVATE` / OTP / banking alerts are masked. `INTERNET` and `ACCESS_NETWORK_STATE` are used **only** for search autocomplete when the **Web suggestions** toggle is turned on.
- **A clean Rust + Android JNI reference:** Zero external Rust crates, exact NDK r28 `JNINativeInterface` bindings, **16 KB ELF page alignment**, and R8/ProGuard-ready release configs.

---

## Features

- **Calm Home Screen:** Accurate real-time clock and date (tap the time to open your Clock app), pinned favorites, a minimalist **Search** pill at the bottom, and a **Settings** icon in the top-right corner. Excluded from the Android Recents switcher (`excludeFromRecents` + `autoRemoveFromRecents` + `singleTask`).
- **Magnetic Alphabet Wave Rail:** Shows **only letters that have installed apps**, vertically centered for comfortable one-handed reach, with an optional floating preview bubble, subtle haptics, and a persisted **Left / Right** rail side toggle.
- **Bar-Free App List:** Draws only visible rows (`firstVisible..lastVisible`) with Rust-computed Gaussian wave transforms. Pull down at the top, press Back, or press Home to glide straight back.
- **Translucent Frosted Search:** Swipe up on Home to open a borderless Search overlay (frosted blur on Android 12+, clean gradient scrim on older devices) with instant local math and on-device **ML Kit Entity Extraction** for natural-language dates that jump straight to your Calendar.
- **In-Launcher Dynamic Island:** Pure-black pill rendered strictly inside Onda (no system-wide overlay):
  - **Live Calls (priority over music):** Dual-harmonic flowing sine wave, drift-free `mm:ss` duration timer (`SystemClock.elapsedRealtime()`), **Open call**, and conditional **End call** when exposed by the dialer/VoIP app.
  - **Music Playback:** Rounded album art thumbnail, 4 animated slate-blue audio bars, and inline **Previous / Play-Pause / Next** controls.
  - **Built-in Simulator Preview:** Open **Settings → Preview Dynamic Island** to test both **Music** and **Call** modes without needing active audio or a live phone call.
- **Themes & Physics Presets:** Obsidian, Paper, and Pure Black (OLED) themes with slate-blue accents, plus **Fluid**, **Snappy**, and **Silk** spring physics presets.

---

## Architecture & Threading

```
┌────────────────────────────────────────────────────────────────┐
│  UI Thread  (Dispatchers.Main · withFrameNanos)                │
│  • Rust stepFrame() → reused FloatArray (0 GC churn)           │
│  • Batched computeAppLayouts() → visible rows only             │
│  • Stops automatically when springs settle (0% idle CPU)       │
│  • Skips handleLock if @Volatile isIndexing == true            │
└───────────────────────────────▲────────────────────────────────┘
                                │ JNI (libonda_engine.so)
┌───────────────────────────────┴────────────────────────────────┐
│  Background Workers                                            │
│  • Dispatchers.IO:      PackageManager queries, icon scaling,  │
│                         DataStore preferences, system intents  │
│  • Dispatchers.Default: TSV packing, Rust indexing/sorting,    │
│                         debounced & cancellable fuzzy search   │
└────────────────────────────────────────────────────────────────┘
```

### Rust Core (`rust_engine/src/`)

| Module | Responsibility |
| --- | --- |
| `jni_sys.rs` | Raw NDK r28 `JNINativeInterface` bindings, null checks, 2 MB incoming string cap, non-panicking Modified UTF-8 / CESU-8 decoding, NUL-safe string output |
| `physics.rs` | Semi-implicit Euler spring solver (240 Hz substepping, capped at 16), NaN/Inf sanitization, 8-sample velocity ring buffer, fling guards |
| `index.rs` | Compact `AppEntry` index, `sort_unstable_by`, O(1) 27-bucket alphabet metadata, Unicode diacritic folding, stack-allocated `[char; 64]` fuzzy buffer |
| `layout.rs` | 3.5σ Gaussian wave cutoff (skips `exp()` for off-screen rows), finite HWUI-safe transforms |
| `engine.rs` / `lib.rs` | Mutex-poison recovery, gesture zone routing, and 27 exported JNI entry points |

### Rust Engine Speed Metrics

Measured directly against `rust_engine/src/` compiled with the same release profile (`opt-level = "z"`, `lto = true`, `codegen-units = 1`, `panic = "abort"`) using a synthetic 250-app dataset:

| Operation | Measured Time | Notes |
| --- | --- | --- |
| **Index & sort 250 apps** (`index_packed`) | **`125.3 µs`** (~0.13 ms) | TSV parse, Unicode folding, `sort_unstable_by`, 27-bucket map |
| **Fuzzy search 250 apps** (`search`) | **`54.7 µs`** (~0.05 ms) | Stack-allocated `[char; 64]` buffer, zero heap churn per entry |
| **Frame physics step** (`step_frame`) | **`168.4 ns`** (~0.00017 ms) | 240 Hz semi-implicit Euler spring substepping |
| **Wave layout math** (`compute_app_layouts`, 250 apps) | **`3.29 µs`** (~0.003 ms) | 3.5σ Gaussian cutoff, skips `exp()` for off-screen rows |

---

## Memory, Battery & Security Safeguards

- **Aggressive `onTrimMemory()` handling:** `TRIM_MEMORY_UI_HIDDEN` shrinks the icon cache to 50%, clears Dynamic Island album art, and drops idle search/ML Kit buffers *without killing the app*. Under `TRIM_MEMORY_RUNNING_LOW` or higher pressure, all cached icons, Coil memory cache, and strong `ImageBitmap` references are evicted and cleanly re-hydrated when you return home.
- **Explicit listener & service cleanup:** `MediaSessionObserver.stop()` unregisters all `MediaController.Callback` and `OnActiveSessionsChangedListener` hooks; `OndaMediaListenerService` clears call state and `PendingIntent` references in both `onListenerDisconnected()` and `onDestroy()`.
- **Untrusted input & intent hardening:** All dynamic `BroadcastReceiver`s use `RECEIVER_NOT_EXPORTED`, there are **zero** static manifest `<receiver>` components, notification/media strings are length-capped with control and bidi-override characters stripped, and every `PendingIntent` checks `creatorPackage` against the posting app or Android telecom before sending.
- **Strict permission footprint:** No `QUERY_ALL_PACKAGES` (uses targeted `<queries>`), no `SYSTEM_ALERT_WINDOW`, no `READ_PHONE_STATE`, no `READ_CALL_LOG`, no `READ_CONTACTS`.

---

## Getting Started

### Requirements

- Android Studio (with SDK 37 / `minSdk = 26`)
- JDK 11+
- *(Optional — prebuilt `.so` libraries are already included for all 4 ABIs)* Rust toolchain + Android NDK `28.2.13676358` to rebuild `libonda_engine.so`

### Build the Android App

```bash
./gradlew :app:assembleDebug
```

For a shrunk, obfuscated release build (requires your signing keystore env vars `KEYSTORE_PATH`, `STORE_PASSWORD`, `KEY_PASSWORD`):

```bash
./gradlew :app:assembleRelease
```

### Rebuild the Rust Engine (All 4 ABIs, 16 KB Page-Aligned)

Install the 4 Android targets once, then run the helper script:

```bash
rustup target add \
  aarch64-linux-android \
  armv7-linux-androideabi \
  x86_64-linux-android \
  i686-linux-android

sh rust_engine/build_android.sh
```

This compiles `arm64-v8a`, `armeabi-v7a`, `x86_64`, and `x86` release libraries directly into `app/src/main/jniLibs/`.

---

## Release Optimization

- **R8 & Resource Shrinking (`app/build.gradle.kts`):** `isMinifyEnabled = true` and `isShrinkResources = true` enabled for `release`, using `proguard-android-optimize.txt` + `app/proguard-rules.pro`.
- **JNI Keep Rules (`app/proguard-rules.pro`):** Preserves `com.example.engine.OndaNativeBridge` and all `native` methods so R8 obfuscation never breaks Rust symbol lookup, keeps manifest entry points and Coroutines/DataStore/ML Kit rules safe, retains sanitized `SourceFile` line numbers, and strips `Log.v` / `Log.d` calls.
- **Rust Size Profile (`rust_engine/Cargo.toml`):**

```toml
[profile.release]
opt-level = "z"
lto = true
codegen-units = 1
panic = "abort"
strip = true
```

---

## Project Layout

```text
app/src/main/java/com/example/
├── MainActivity.kt                  # Single singleTask activity, package receiver, onTrimMemory
├── data/
│   ├── AppRepository.kt             # IO app discovery, byte-capped LruCache icon loader, intents
│   ├── LauncherPreferences.kt       # DataStore (favorites, hidden, theme, physics, rail side, etc.)
│   ├── MediaSessionObserver.kt      # Event-driven music state, 96px art downscale, creator checks
│   ├── OndaMediaListenerService.kt  # CATEGORY_CALL / CallStyle listener with text/intent sanitization
│   └── SmartSearchEngine.kt         # Instant math + on-device ML Kit date parsing
├── engine/
│   ├── OndaNativeBridge.kt          # 27 external @JvmStatic JNI declarations
│   └── OndaEngineSession.kt         # Thread-safe handle wrapper, reused buffers, @Volatile isIndexing
├── model/LauncherModels.kt          # Immutable UI, prefs, call, media, and frame snapshot models
├── ui/
│   ├── components/                  # DynamicIslandPill, AlphabetWaveRail, ClockHeader, SearchOverlay, SettingsSheet
│   ├── screens/                     # LauncherRootScreen, LauncherHomeContent, AllAppsWaveContent
│   └── theme/                       # Obsidian, Paper, and Pure Black OLED M3 themes
└── viewmodel/LauncherViewModel.kt   # IO/Default/Main orchestration, debounced search, preview controls

rust_engine/
├── Cargo.toml
├── build_android.sh                 # Builds all 4 ABIs with 16 KB page alignment
└── src/                             # Zero-dependency pure Rust core (jni_sys, physics, index, layout, engine, lib)
```

---

## Contributing & Security Review Notes

Contributions are welcome! When submitting or reviewing PRs:

- **Android/Kotlin changes:** Verify no new `android:exported="true"` components lack explicit permission guards, keep dynamic receivers `RECEIVER_NOT_EXPORTED`, sanitize untrusted notification/media text, and keep heavy work off `Dispatchers.Main`.
- **Rust JNI changes (`rust_engine/src/jni_sys.rs`):** Carefully review any `unsafe` block — double-check `JNINativeInterface` vtable indices, pointer null checks, array bounds clamping, and matching `Get*` / `Release*` calls. Rebuild all 4 ABIs via `rust_engine/build_android.sh` when modifying Rust code.
- **No unnecessary permissions:** Keep Onda free of `QUERY_ALL_PACKAGES`, `SYSTEM_ALERT_WINDOW`, analytics SDKs, and background polling loops.

---

## Privacy & License

- **Notifications stay 100% on your device:** Notification Access (`OndaMediaListenerService`, guarded by Android's `BIND_NOTIFICATION_LISTENER_SERVICE`) runs strictly in RAM for inline app previews (1–2 latest on Home, all matching apps when scrolling alphabets), live call status, and media controls. Nothing is written to disk, printed to Logcat, or transmitted over the network; state is cleared immediately on disconnect/destroy.
- **Sensitive alert protection:** `VISIBILITY_SECRET` notifications are skipped entirely. `VISIBILITY_PRIVATE` notifications fall back to `publicVersion` (or a generic placeholder), and OTP / 2FA / banking / UPI alerts are masked as `Sensitive alert · Content hidden for privacy`.
- **Network usage is strictly opt-in:** `INTERNET` and `ACCESS_NETWORK_STATE` are used **only** for search autocomplete suggestions when **Settings → Behavior & Display → Web suggestions** is enabled (and are automatically skipped when offline). The Rust engine (`libonda_engine.so`) remains 100% offline with zero external dependencies.

Licensed under the [MIT License](LICENSE).
