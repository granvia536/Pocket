# Pocket

Native Android personal terminal for the Redmi Note 12 Pro+.

## Features
- Kotlin and Jetpack Compose.
- Local Gemma inference through Google's LiteRT-LM Kotlin runtime.
- User selects a local .litertlm model file; model weights are not bundled in the APK.
- GPU initialisation with CPU fallback.
- Spanish (Spain) and Central Catalan translation workflows.
- Exact kilometres/miles and stones/kilograms conversions.
- Offline-preferred Android speech recognition.
- Animated dark terminal gradient, monospace output, typewriter reveal and optional word sounds.
- No API keys, no cloud inference and no Internet permission.

## Build and install
The GitHub Actions workflow builds a debug APK on every push to main and can also be started manually from the Actions tab. Download the artifact named Pocket-debug-apk from a completed workflow run. It contains app-debug.apk.

## Select the model
1. Install Pocket.
2. Open Settings.
3. Choose the Gemma 3 1B INT4 LiteRT-LM file ending in .litertlm.
4. Pocket copies it into private app storage and attempts GPU initialisation, falling back to CPU if required.

The model is deliberately not stored in GitHub or bundled into the APK. Voice recognition requests offline recognition; actual offline availability depends on the Android speech service and installed language packs.

LiteRT-LM Android dependency: com.google.ai.edge.litertlm:litertlm-android:0.20.0.
