# LLVM Studio (Android 15)

Starter Android Studio project for **read-only ELF inspection**.

## Features
- Android 15 target (API 35), min API 26
- Storage Access Framework file picker (no broad storage permission)
- AArch64 disassembly, ELF file headers, section headers and symbol table
- First 4096 bytes HEX preview
- Terminal-style monospace output

## Build
1. Open this folder in Android Studio (Ladybug or newer).
2. Install Android SDK Platform 35 and a compatible Android Gradle Plugin.
3. Sync Gradle, then Build > Build APK(s).

## llvm-objdump runtime
This starter project intentionally does not ship a prebuilt LLVM executable.
Build or obtain a trusted **Android arm64-v8a** `llvm-objdump` executable that is compatible with the device Android API level. Place it in the app's private runtime directory as:
`<app filesDir>/bin/llvm-objdump`

The app's current UI does not yet include an installer for that executable. For production, bundle a legally distributable Android-compatible build and copy it from assets to `filesDir/bin` on first launch. A desktop Linux/Windows/macOS NDK `llvm-objdump` will not run on Android.

## Safety / scope
This starter is an inspection tool. It does not modify or patch input ELF files. The HEX view is read-only. Save/export and a full terminal command editor can be added for benign test binaries, with safeguards such as working on copies and preserving originals.
