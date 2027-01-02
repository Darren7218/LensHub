# DarrenHub (v6.0)

General personal app store, multi-source updater, GPU driver manager, backup vault, and control plane for Darren's Android & Wear OS apps — including the `*Lens` suite (`MoneyLens`, `CarLens`, `DealLens`, `CareerLens`, `BatteryLens` / `.preview33`, `StorageLens`), **DroidDeck** (native GitLab `droiddeck/DroidDeck` API + `Darren7218/DroidDeck` GitHub mirror fallback), the **Legado fork** (`Darren7218/legado`, `app-app-release.apk` + deep ZIP backup stats), **Adreno/Turnip GPU drivers** (`K11MCH1/AdrenoToolsDrivers` + optional non-Adreno), Wear OS companions (`Battery Companion`, `Lunar Date`), local Watch8 Classic watch faces (`Cinnamoroll`, `Gardevoir`), plus **GitHub repo auto-discovery**, **portable catalog export/import**, and **local APK sideload/import**.

> **Package identity:** DarrenHub keeps `applicationId = "com.lenshub.app"` and `com.lenshub.permission.BRIDGE` so all existing `*Lens` companion apps stay connected without reinstalling.

Every data-bearing `*Lens` app remains **100% offline** (no `INTERNET` permission); `DarrenHub` handles GitHub Release updates (including self-updates), repo auto-discovery, local APK importing/caching, streaming backup verification (including Legado backup ZIPs) and `.lensbundle` archives with recoverable Recovery Keys, signature-protected `lens-bridge-v3` IPC, expense bridging, TLS LAN sync with Windows, Watch8 Wireless ADB pushing, and configurable home-screen widgets.

## Features (v6.0 · Multi-Source Store, Resumable Downloads & Driver Hub)

- **Multi-Source Engine (`GitHub`, `GitLab`, `Direct URL`, `Local APK`):**
  - Native **GitLab Releases API v4** (`GitLabReleaseParser` + `MultiSourceReleaseClient`) — `DroidDeck` pulls straight from `gitlab.com/droiddeck/DroidDeck` with automatic fallback to `Darren7218/DroidDeck`!
  - Full **Edit Source** dialog for any app, plus **Export / Import `darrenhub-catalog.json`**.
- **Resumable Downloads & App Detail Sheet:**
  - HTTP **`Range` / `206 Partial Content` resumable downloader** (`ResumableDownloader`) with `.part`/`.meta` sidecars, live speed (MB/s), **Pause / Resume / Cancel**, and auto-cleanup of orphaned `.part` files (>7 days).
  - Rich **`AppDetailDialog`**: star favorites, **variant picker** (`DroidDeck` standard / `-antutu` / `-ludashi` / `-pubg`), **TOFU certificate pinning** for third-party/forked apps (`TrustPinEvaluator`), release notes, backup summary, Watch8 push history, `Open`, `App Info`, `Edit Source`, and `Uninstall`.
- **GPU / Turnip Driver Hub:**
  - Tracks **`K11MCH1/AdrenoToolsDrivers`** (recommended for Galaxy S25 Ultra Adreno 830) and optional **`The412Banner/droiddeck-nonadreno-drivers`**, saving `.adpkg.zip` / `.zip` drivers directly to a SAF folder with SHA-256 verification.
- **Store Home (`Store` tab):**
  - Searchable catalog across categories (`Lens Suite`, `Gaming`, `Reading`, `Tools`, `Wear OS`, `Watch Faces`, `Other`) with `All` / `Installed` / `Updates` quick filters, 2×2 action bar (`Sync Sources`, `Discover`, `Import APK`, `GPU Drivers`), and 1-tap `Update`, `Get`, `Push`, `APK`, and `Open` buttons.
  - **Built-in Catalog (13 apps/faces):** `DarrenHub`, `DroidDeck`, `Legado (Fork)`, `MoneyLens`, `CarLens`, `DealLens`, `CareerLens`, `BatteryLens` (with `.preview33` fallback), `StorageLens`, `Battery Companion`, `Lunar Date`, `Cinnamoroll Face`, and `Gardevoir Face`.
- **Hardening, Icon & CLI v3:**
  - New **DarrenHub** adaptive icon + One UI monochrome layer; `LAN Console v3` PIN rate-limiting (5 failures → 60s `429` lockout) + `/api/catalog` export; `tools/lensdeck.ps1` v3 (`catalog-pull`, `mirror-droiddeck`); ready-to-drop [droiddeck-gitlab-mirror.yml](docs/droiddeck-gitlab-mirror.yml).
  - Note: `targetSdk` remains `36` (`compileSdk = 37`) pending on-device Android 17 validation.

- **Hardening & Disaster Recovery (`v4.0`):**
  - **Recoverable Auto-Bundle Recovery Key & Emergency Recovery Kit:** Human-readable Crockford Base32 key (`LENS-XXXXX-XXXXX-XXXXX-XXXXX-XXXXX`), QR code + `.txt` export + acknowledgement banner + key rotation + non-destructive *Bit-Rot Check*.
  - **Cold-Start Biometric Lock Shield:** Synchronous `SharedPreferences` background timestamp checked in `onCreate()` before the first Compose frame (zero flash of sensitive data).
  - **Correlated `SuiteAutoBackupWorker`:** Awaits real `BACKUP_RESULT` per `requestId` (`BackupExportCoordinator`, 45s timeout) and holds rolling pruning for any app that failed, timed out, or shrank >40%.
  - **Off-Main `PackageSnapshotCache`:** Eliminates synchronous `PackageManager` IPCs inside `LensHubViewModel.combine`.
  - **Suite Health Score (0–100):** Transparent breakdown (Backups 35, Updates 25, Signing 20, Integrity 20) with tap-to-fix deductions.
- **Power Updater v2 (`Updates` tab):**
  - Bounded parallel checks (`Semaphore(4)`) with HTTP **ETag (`304 Not Modified`)**, ABI-aware APK selection, optional SHA-256 checksum check, signing-cert mismatch gate, **LensHub self-update** (always ordered **last** in batch queues), release *History*, *APKs* asset picker, Markdown changelogs, and per-app `STABLE`/`PRERELEASE` channel + asset regex filter.
  - Persistent Room-backed **Update Queue** with upfront pre-flight verification, auto-advancing `PackageInstaller` callbacks, *Skip*/*Clear*, and optional **Shizuku** (`dev.rikka.shizuku:api:13.1.5`) silent background install UserService when enabled & authorized.
  - Direct **Push Watch** TCP Wireless ADB client (`AdbProtocol`, RSA-2048 key, `pm install -r -S`, version readback) + copyable `adb` fallback for Galaxy Watch8 Classic.
- **Vault v2 (`Vault` tab):**
  - Zero-OOM streaming `BackupClassifier.inspectStream` & `LensBundleCodec` (32 KB buffers, incremental metadata cache, `verifyStream` non-destructive GCM drill).
  - Weekly charging-only **`VaultIntegrityWorker`** bit-rot drill, **Diff** snapshot inspector (JSON arrays / ZIP entries / schema delta), **3-2-1 secondary SAF mirror** (`.lensbundle` + `.sha256` sidecar), and artifact filter chips.
- **`lens-bridge-v3` Cross-App Ecosystem:**
  - Shared contract module published to Maven Local (`com.lenshub:lens-bridge-contract:3.0.0`): [LensBridgeContract.kt](lens-bridge-contract/src/main/kotlin/com/lenshub/contract/LensBridgeContract.kt)
  - **`ACTION_SYNC_ALERTS`:** Atomic alert replacement clearing paid bills, redeemed vouchers, past interviews, and resolved low-storage alerts across `MoneyLens`, `CarLens`, `DealLens`, `CareerLens`, and `StorageLens` (preserving dismissed IDs).
  - **`ACTION_RESTORE_BACKUP` → `ACTION_RESTORE_RESULT`:** Foreground preview-and-confirm `LensRestoreActivity` inside all 5 stateful apps (`MoneyLens`, `CarLens`, `DealLens`, `CareerLens`, `BatteryLens`) that automatically ticks the Restore Checklist on success.
  - **Expense Bridge:** Searchable/filterable queue, *Send All (N)*, optional auto-forward, CSV export, 1-tap *Bridge via LensHub* in `DealLens` (`SavedScreen.kt`), and remembered *Also send to MoneyLens* toggle in `CarLens` (`AddFuelDialog.kt`, `AddExpenseDialog.kt`).
- **Encrypted LAN Sync v2 & Windows CLI (`tools/lensdeck.ps1`):**
  - **Foreground Service + Ephemeral EC P-256 TLS 1.3** (`SelfSignedTlsCert`) + **QR code pairing** + **mDNS/NSD** (`_lenshub._tcp.`) + zero-CDN **embedded Web Control Console** (`GET /`, PIN-protected `/api/*`, XSS-escaped rendering, drag-and-drop APK push with WebCrypto SHA-256).
  - **`tools/lensdeck.ps1` (PowerShell 7+):** `status`, `build`, `push`, `pull-vault`, `verify`, `inspect`, `unpack` (offline `.lensbundle` AES-256-GCM decryptor!), `sign-studio`, `release` (`gh release create`), `adb-watch`.
- **Widgets & OS Integration:**
  - 4 adaptive Material 3 widgets (`2×2`, `4×2`, `4×1` Action Strip, `4×3` Command Board) with **`WidgetConfigActivity`** (pick any 4 apps, theme preset, per-widget privacy mask), zero hardcoded widget strings, One UI Quick Settings tile, and launcher shortcuts.
- **Unified Personal Release Signing:**
  - Opt-in `~/.android/lens-suite.properties` / `LENS_KEYSTORE_*` signing config in `app/build.gradle.kts` (falls back to local `debug.keystore` so builds work out of the box). Run `pwsh .\tools\lensdeck.ps1 sign-studio` to create `lens-suite.jks` interactively without exposing passwords. See [signing-suite.gradle.kts.example](docs/signing-suite.gradle.kts.example).

## Modules

- `:lens-bridge-contract` — Zero-dependency canonical `lens-bridge-v3` contract (`maven-publish`)
- `:domain` — Pure Kotlin JVM models & logic (`StoreFilter`, `GitLabReleaseParser`, `TrustPinEvaluator`, `DriverAssetSelector`, `LegadoZipInspector`, `CatalogCodec`, `BackupClassifier`, `BackupDiffInspector`, `RecoveryKey`, `RetentionPolicy`, `SigningAuditor`, `SuiteHealthScorer`, `UpdateQueuePlanner`, `QrCodeEncoder`, `LanSyncAuth`, `ExpenseParser`, `WidgetSnapshotBuilder`, `MarkdownLines`)
- `:data` — Room **v6** (`lenshub.db`, `MIGRATION_1_2` → `MIGRATION_5_6`), DataStore, Android Keystore `SecretStore`, streaming `.lensbundle` codec (`verifyStream`), `MultiSourceReleaseClient` (GitHub + GitLab + Direct URL), `ResumableDownloader` (HTTP `Range`), `DriverSourceClientImpl`, `BackupExportCoordinator`
- `:platform` — `PackageSnapshotCache`, `PackageInstaller`, Shizuku `UserService` (`ILensHubShizukuService.aidl`), `SelfSignedTlsCert`, `LanSyncServer` v3 + `LanSyncForegroundService`, `WatchAdbClientImpl` (`AdbProtocol`), `SuiteAutoBackupWorker`, `VaultIntegrityWorker`
- `:ui` — Compose Material 3 screens (`Store`, `Updates`, `Vault`, `Bridge`, `Settings`), dialogs (`AppDetailDialog`, `EditSourceDialog`, `DriversDialog`, `DiscoverGitHubDialog`), `HubStoreDelegate`, `QrCodeView`, `UpdateQueueController`, `LensHubViewModel`
- `:app` — `MainActivity` (Cold-Start Lock Shield), `LensBridgeReceiver`, `InstallResultReceiver`, `LensHubTileService`, `WidgetConfigActivity`, 4 widgets, launcher shortcuts

## Build & Verify

```powershell
.\gradlew.bat :data:kspDebugKotlin --console=plain
.\gradlew.bat :domain:test :data:testDebugUnitTest :platform:testDebugUnitTest :lens-bridge-contract:test :lens-bridge-contract:publishToMavenLocal :app:lintDebug :app:assembleRelease --console=plain
```

Release APK output: `app/build/outputs/apk/release/app-release.apk` (R8 minified, `v4.0.0`).

## Notes & Real-Device Follow-Ups

- Classic ADB TCP `5555` is supported directly from phone→Watch8 after pairing once (`adb tcpip 5555` or `lensdeck.ps1 adb-watch`); full on-phone Android 11+ Wireless Debugging **SPAKE2+mTLS** pairing code exchange is not yet implemented.
- Shizuku silent installs use a `UserService` running `pm install -r -i com.lenshub.app -S <size>`; test on your Galaxy S25 with Shizuku active to confirm One UI allows shell UID installs for your suite.
- `LensHub` v4 Room `MigrationTestHelper` instrumentation tests and Compose `createComposeRule` UI tests require an Android emulator/device and are not yet added to the JVM unit suite.
