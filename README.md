# fintrace-mobile-app

The mobile app of fintrace, a personal finance ledger. It works offline: what is entered on the phone is
kept there and sent to fintrace once the phone is online again.

Kotlin Multiplatform with Compose Multiplatform. Android comes first; iOS is a target of the same code.

**Status:** in development. Sign-in, the overview, the accounts, the feed, the entry forms and the offline queue are
in place; managing accounts and categories, and the statistics, are not.

## Build and run

The API client is generated during the build from the `openapi.json` of the Core release pinned as
`coreApiVersion` in `gradle.properties`, downloaded from GitHub. `-PcoreSpec=<path>` takes a local file instead.

You need a JDK 21 and the Android SDK, with `JAVA_HOME` and `ANDROID_HOME` pointing at them.

```bash
./gradlew :androidApp:assembleDebug     # the debug APK, in androidApp/build/outputs/apk/debug/
./gradlew :androidApp:installDebug      # install it on a running emulator or a connected phone
./gradlew testAndroidHostTest           # tests
```

The iOS framework can be linked only on macOS. There is no Xcode project yet.

## Release

Pushing a tag `vX.Y.Z` builds a signed APK of that version and attaches it to the GitHub release, with its SHA-256
checksum. The workflow needs two repository secrets:

| Secret | Holds |
| --- | --- |
| `RELEASE_KEYSTORE_BASE64` | the PKCS12 keystore, its key named `fintrace`, in Base64 |
| `RELEASE_KEYSTORE_PASSWORD` | its password |

An update installs only over an app signed with the same key, so the keystore needs a backup outside GitHub: a secret
cannot be read back.
