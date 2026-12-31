# CLAUDE.md

The mobile app of fintrace, a personal finance ledger: Kotlin Multiplatform with Compose Multiplatform.
Android first; iOS is a target of the same code. It is to work offline.

## Stack

Versions live in `gradle/libs.versions.toml` and **change only through the coordinator**: Kotlin 2.5.0,
Compose Multiplatform 1.13.0 (Material 3), AGP 9.5.3, Gradle 9.9.4 on a JDK 21 daemon, Navigation Compose
2.10.0, Lifecycle 2.11.0, Koin 4.2.2, Ktor 3.6.3, SQLDelight 2.4.1 (dialect SQLite 3.18), coroutines
1.11.0, kotlinx-serialization 1.13.0, kotlinx-datetime 0.9.1, WorkManager 2.12.0, OpenAPI Generator 7.14.0, Spotless with ktlint
1.8.0. `compileSdk` 37.2, `targetSdk` 36, `minSdk` 29.

## Modules

| Module | Holds |
| --- | --- |
| `androidApp` | the Android application: activity, Koin start-up, manifest |
| `composeApp` | `App()`, navigation, wiring; the iOS framework `ComposeApp` |
| `core:domain` | the types and interfaces the screens read and write through, the queued write |
| `core:api` | the client of fintrace's API |
| `core:data` | the local database, the pull, the queue, the replay |
| `core:auth` | sign-in and token storage |
| `core:ui` | theme, shared components, how money is written |
| `core:fakes` | `FakeWorld`: those interfaces on synthetic data, one `Scenario` each |
| `feature:*` | one per screen group: overview, accounts, feed, forms, manage, statistics, settings |

`build-logic` holds the convention plugins; a module's `build.gradle.kts` stays a few lines.

- **A feature depends on `core:domain` and `core:ui` alone**, its tests on `core:fakes` too. What each module may use
  is the table in `build-logic/src/main/kotlin/ModuleRules.kt`, and the build fails on anything else.
- **No Compose in `core:domain`, `core:api`, `core:data`, `core:auth` or `core:fakes`.**
- `core:data`, `core:auth` and each feature export one Koin module, listed in `composeApp`'s `Koin.kt`; the rest of
  `core:data` and `core:auth` is `internal`.
- A screen is a pair: `AccountsScreen(…)` finds its view model, `AccountsContent(state, …)` only draws. It knows no
  route and gets lambdas.
- Another workspace, a sign-out or an erased copy replaces every page and clears its view models. Work that must finish
  regardless, signing out itself, cannot run in a `viewModelScope`.
- `core:data`: `queued_write` is only altered, never dropped. A write's `@SerialName` and fields are permanent: a
  changed shape raises `WRITE_FORMAT` and adds a step and a fixture.
- An amount is drawn by `MoneyText` or `BalanceText` alone, but for an average: `CentsText`, and a chart's axis:
  `formatAxisAmount`.

## The fakes

`core:fakes` is in the debug build only, never in a release. Its scenarios start the app:

```bash
adb shell am start -S -n com.github.melancholic.fintrace/.FakeActivity --es scenario PENDING
adb shell cmd uimode night yes                          # dark; `no` for light
adb shell settings put system font_scale 2.0            # the largest text
```

Tests build a `FakeWorld(Scenario.…)`; previews live in `androidApp/src/debug`, one file per feature. The plain
`MainActivity` signs in against the realm (AppAuth, tokens under a Keystore key) from the welcome page; on iOS
sign-in is not built yet.

## The API client

`core:api` generates models and API classes into `build/` from the `openapi.json` of the Core release
`coreApiVersion` (`gradle.properties`), or from `-PcoreSpec=<path>`, relative to the repository root, for an
unreleased one. Never edit or commit generated code; never copy a DTO by hand. `CoreClient` is the entry
point, and every call throws by itself: `CoreRefusal` when Core refused the write (a 4xx with a code, 401, 403,
429 and `ROUTE_NOT_FOUND` aside), `NoVerdict` for any other answer that is not a success.

- A replay pauses on every exception but `CoreRefusal` and rethrows cancellation. **It reads the answer to a create
  for its id**: another one than the phone's means a Core that ignores the id sent. No other write's body is needed.
- `extraHeaders` go with every request and are masked in the log; `onDate` hears the `Date` of Core's successful
  answers, not of a page in between.

- A `number` is `Decimal`, the digits as they came; an amount is `toTenThousandths()` / `ofTenThousandths()`,
  which fail rather than round or wrap. Core's `numeric(19,4)` is wider than a `Long` of ten-thousandths.
- Compare amounts by `toTenThousandths()`: `Decimal`'s equality is of digits.
- A `date-time` is `OffsetTimestamp`, local time and offset; never an `Instant` on the wire.
- The feeds' `oneOf` items are written by hand (`FeedItems.kt`), as are the files listed in
  `.openapi-generator-ignore`: a new item type in Core needs a case there.

## Rules

- Tests first, in `commonTest`.
- An amount never passes through `Double`, nor `Float` but in the charts' `position`, for a place on the screen.
- No money arithmetic beyond the balance estimate of pending writes (design record §3.7).
- No real financial data in fixtures or screenshots.
- Texts live in `composeResources/values/strings.xml` of the module that shows them; only the launcher label
  is an Android resource.
- The text the app writes is in one language, English for now, whatever the phone's; only what a user named differs,
  and system components (the date picker) are excepted. A formatter takes the app's locale, never the phone's.

## Commands

`JAVA_HOME` a JDK 21, `ANDROID_HOME` the Android SDK.

```bash
./gradlew :androidApp:assembleDebug        # build the debug APK
./gradlew testAndroidHostTest              # host tests
./gradlew :build-logic:test                # the module rules
./gradlew spotlessCheck :androidApp:lintDebug
./gradlew :composeApp:compileKotlinIosArm64   # iOS compile; linking needs macOS
./gradlew :androidApp:installDebug         # install on the running emulator
adb shell am start -n com.github.melancholic.fintrace/.MainActivity
```

A local build formats the Kotlin it compiles; CI only checks. From the emulator the local stack is
`http://10.0.2.2:8100`; only a debug build may use cleartext, and only to that address.

CI compiles the iOS code on Linux. The framework is linked on a Mac by the `iOS framework` workflow, started by
hand: after a version change, and before anything iOS is built on it.
