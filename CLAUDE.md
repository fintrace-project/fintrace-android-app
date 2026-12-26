# CLAUDE.md

The mobile app of fintrace, a personal finance ledger: Kotlin Multiplatform with Compose Multiplatform.
Android first; iOS is a target of the same code. It is to work offline.

## Stack

Versions live in `gradle/libs.versions.toml` and **change only through the coordinator**: Kotlin 2.5.0,
Compose Multiplatform 1.13.0 (Material 3), AGP 9.5.3, Gradle 9.9.4 on a JDK 21 daemon, Navigation Compose
2.10.0, Koin 4.2.2, Ktor 3.6.3, kotlinx-serialization-json 1.13.0, kotlinx-datetime 0.9.1, OpenAPI Generator
7.14.0, Spotless with ktlint 1.8.0. `compileSdk` 37.2, `targetSdk` 36, `minSdk` 29.

## Modules

| Module | Holds |
| --- | --- |
| `androidApp` | the Android application: activity, Koin start-up, manifest |
| `composeApp` | `App()`, navigation, wiring; the iOS framework `ComposeApp` |
| `core:api` | the client of fintrace's API |
| `core:data` | the local database, the pull, the queue, the replay |
| `core:auth` | sign-in and token storage |
| `core:ui` | theme and shared components |
| `feature:*` | one per screen group: overview, accounts, feed, forms, manage, statistics, settings |

`build-logic` holds the convention plugins; a module's `build.gradle.kts` stays a few lines.

- **No feature depends on another feature** (the build fails on it).
- **No Compose in `core:api`, `core:data` or `core:auth`.**

## The API client

`core:api` generates models and API classes into `build/` from the `openapi.json` of the Core release
`coreApiVersion` (`gradle.properties`), or from `-PcoreSpec=<path>`, relative to the repository root, for an
unreleased one. Never edit or commit generated code; never copy a DTO by hand. `CoreClient` is the entry
point, and every call throws by itself: `CoreRefusal` when Core refused the write (a 4xx with a code, 401, 403
and 429 aside), `NoVerdict` for any other answer that is not a success.

- A replay pauses on every exception but `CoreRefusal`, rethrows cancellation, and needs no body of a write
  that succeeded.

- A `number` is `Decimal`, the digits as they came; an amount is `toTenThousandths()` / `ofTenThousandths()`,
  which fail rather than round or wrap. Core's `numeric(19,4)` is wider than a `Long` of ten-thousandths.
- Compare amounts by `toTenThousandths()`: `Decimal`'s equality is of digits.
- A `date-time` is `OffsetTimestamp`, local time and offset; never an `Instant` on the wire.
- The feeds' `oneOf` items are written by hand (`FeedItems.kt`), as are the files listed in
  `.openapi-generator-ignore`: a new item type in Core needs a case there.

## Rules

- Tests first, in `commonTest`.
- An amount never passes through `Double`.
- No money arithmetic beyond the balance estimate of pending writes (design record §3.7).
- No real financial data in fixtures or screenshots.
- Texts live in `composeResources/values/strings.xml` of the module that shows them; only the launcher label
  is an Android resource.

## Commands

`JAVA_HOME` a JDK 21, `ANDROID_HOME` the Android SDK.

```bash
./gradlew :androidApp:assembleDebug        # build the debug APK
./gradlew testAndroidHostTest              # host tests
./gradlew spotlessCheck :androidApp:lintDebug
./gradlew :composeApp:compileKotlinIosArm64   # iOS compile; linking needs macOS
./gradlew :androidApp:installDebug         # install on the running emulator
adb shell am start -n com.github.melancholic.fintrace/.MainActivity
```

A local build formats the Kotlin it compiles; CI only checks. From the emulator the local stack is
`http://10.0.2.2:8100`; only a debug build may use cleartext, and only to that address.

CI compiles the iOS code on Linux. The framework is linked on a Mac by the `iOS framework` workflow, started by
hand: after a version change, and before anything iOS is built on it.
