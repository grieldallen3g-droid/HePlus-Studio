# He+ Studio for Android — 0.2.0 developer build

He+ Studio is a native Android application project with the **official He+ v1.0.0 interpreter embedded inside the app**. The installed app does not require Pydroid, a separate Python installation, or a terminal.

## Included in this build

- Native Android interface with a dark code-editor layout.
- Basic He+ syntax highlighting for strings, comments, keywords, and numbers.
- Create and switch between local projects; create, open, and save `.hep` files.
- Import and export source files using Android's document picker.
- Run the current editor buffer with the embedded interpreter.
- Syntax check without executing the program.
- `askin()` support through a pre-run multiline input dialog (one value per line).
- Console output and runtime error reporting.
- Built-in examples and the bundled He+ language reference.
- App launcher icon and Android intent handling for supported text/`.hep` file opens.
- GitHub Actions workflow to compile and upload an installable debug APK.

The language engine at `app/src/main/python/hep_v10.py` is copied byte-for-byte from the He+ v1.0.0 Android distribution. The UI and interpreter bridge are separate.

## Build an APK with GitHub Actions

1. Create a GitHub repository.
2. Upload the **contents** of this project folder (`heplus_studio`) to the repository root.
3. Open the repository's **Actions** tab.
4. Select **Build He+ Studio APK**, then choose **Run workflow** (or push to `main`/`master`).
5. Wait for the workflow to finish successfully.
6. Open the completed workflow run and download the `HePlus-Studio-Android-debug` artifact.
7. Extract the artifact and install `app-debug.apk` on your Android phone. Android may ask you to allow installs from the app used to open the APK.

The workflow runs the Python bridge tests first, then uses JDK 17, Android SDK 35, NDK 26.1, Gradle 8.7, Android Gradle Plugin 8.6.1, and Chaquopy 16.0.0 to assemble the APK. The first build downloads Android and Python build dependencies and needs internet access.

## Local build

Open this folder in Android Studio with JDK 17 and Android SDK Platform 35 installed, sync Gradle, then run `:app:assembleDebug`. The output is `app/build/outputs/apk/debug/app-debug.apk`.

## Tests

Run the Android bridge tests from this folder:

```bash
python -m unittest discover -s tests -v
```

The He+ interpreter's full v1.0.0 suite is included in the original language distribution. The Android build workflow runs the five bridge tests before compiling the app.

## Known limitations — important

This is a substantially expanded **developer build**, not yet a finished public release. The following still require further implementation or real-device verification:

- This environment does not contain Android SDK/NDK or Gradle, so no APK has been compiled here.
- The APK has not been installed or tested on a physical Android device. GitHub Actions must complete successfully before an installable APK exists.
- `askin()` inputs are collected in one dialog before execution; the app does not yet pause and request each value interactively during program execution.
- The editor has basic syntax coloring, but not a full IDE-grade parser-aware editor, line-number gutter, tabs, or code completion.
- The project browser supports local `.hep` files and project switching, but not nested folder management, Git integration, or package publishing.
- Android `.hep` file association varies by file manager/document provider and must be checked on the target phone.
- No debugger, formatter, linter, or game-development framework is included in this Android app build.
- This workflow creates a **debug APK**, not a signed production release. A release requires a securely managed signing key, release build configuration, and device testing. Publishing to Google Play additionally requires a developer account and store review.
- A redistribution license has not been selected. Choose a license before public distribution of the project.

Do not describe this build as Play Store-ready until those release tasks are completed.
