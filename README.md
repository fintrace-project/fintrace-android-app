# fintrace-android-app

The mobile app of fintrace, a personal finance ledger. It is to work offline: what is entered on the phone
will be kept there and sent to fintrace once the phone is online again.

Kotlin Multiplatform with Compose Multiplatform. Android comes first; iOS is a target of the same code.

**Status:** just started: the app opens on an empty start screen.

## Build and run

You need a JDK 21 and the Android SDK, with `JAVA_HOME` and `ANDROID_HOME` pointing at them.

```bash
./gradlew :androidApp:assembleDebug     # the debug APK, in androidApp/build/outputs/apk/debug/
./gradlew :androidApp:installDebug      # install it on a running emulator or a connected phone
./gradlew testAndroidHostTest           # tests
```

The iOS framework can be linked only on macOS. There is no Xcode project yet.
