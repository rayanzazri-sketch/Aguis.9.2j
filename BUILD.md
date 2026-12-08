# Building JARVIS AI

> Status: the source has NEVER been compiled by its authors (no Android SDK was available while writing it).
> Expect a few compile errors on the first build; fix them first, then test on a real phone.

## Option A: no PC (GitHub Actions builds the APK for you)
1. Create a new empty GitHub repository and upload the contents of this folder (the folder that contains `settings.gradle.kts`).
2. Open the **Actions** tab, choose **Build JARVIS APK**, press **Run workflow**.
3. When it finishes, open the run and download the artifact **jarvis-debug-apk**. Unzip it and install the `.apk`
   (allow "install unknown apps"). If the run fails, open the red step and read the first `error:` line.
   The workflow also downloads llama.cpp for the on-device engine and automatically retries WITHOUT it if the native part fails.

## Option B: Android Studio (PC)
1. Open this folder in Android Studio (Koala or newer, JDK 17). Let Gradle sync (it creates the wrapper).
2. Optional on-device engine: run `scripts/fetch_llama_cpp.sh` (needs git) BEFORE syncing. Without it the app builds fine, local GGUF models can be imported/inspected but not run.
3. Run `./gradlew testDebugUnitTest assembleDebug`. APK: `app/build/outputs/apk/debug/app-debug.apk`.

## Release APK
Create `keystore.properties` next to `settings.gradle.kts` with `storeFile`, `storePassword`, `keyAlias`, `keyPassword`, then `./gradlew assembleRelease`.
R8/minify is OFF by default. Test it with `gradle assembleRelease -Pminify=true` (CI also produces this APK as artifact `release-r8-apk-and-logs`, with mapping.txt). Install it on a phone and re-run the checklist before making it the default.

## First-run checklist on the phone
Add an API key in AI Models (or import a GGUF) > chat > Settings: overlay + microphone + notifications permissions > start floating assistant > Agent Tasks.
