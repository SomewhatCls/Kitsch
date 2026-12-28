# Agent Guidelines & Project Conventions

Follow these rules strictly for all feature development, refactoring, debugging, and release preparation in **Kitsch** (`de.nextinternet.kitsch`), a free, non-commercial, open-source Android client for itch.io distributed via GitHub Releases.

---

## 1. Project Identity, Stack & Structure
* **Package / Application ID:** `de.nextinternet.kitsch`
* **SDK & Toolchain:** `minSdk = 26` (Android 8.0), `targetSdk = 36`, `compileSdk = 37.1`, Java 17, Kotlin + KSP, Hilt, Room, DataStore, WorkManager, OkHttp/Retrofit, Kotlinx Serialization, Jsoup, Coil 3, Tink, AboutLibraries.
* **No Google Play Services:** Kitsch is a standalone FOSS app distributed on GitHub Releases. Do not add Play Services or Play-only dependencies.
* **Package Layout (`app/src/main/java/de/nextinternet/kitsch/`):**
  * `core/network/` — OkHttp/Retrofit DI, `AuthHeaderInterceptor`, `UserAgentAndBackoffInterceptor`, `CustomTabsLauncher`.
  * `core/database/` — Room database (`KitschDatabase`), entities, DAOs (`GameDetailDao`, `InstalledGameDao`, `DownloadTaskDao`).
  * `core/installer/` — `ApkInstaller` (serialized FIFO session queue), `ApkArchiveExtractor`, `InstallResultReceiver`, `InstallEventBus`.
  * `core/designsystem/` — `KitschTheme`, dynamic/game-page color schemes, typography, `SmoothCollapsingTopAppBar`.
  * `core/notifications/` — `AppForegroundTracker`, `DownloadNotificationManager`.
  * `data/` — `api/` (itch.io REST DTOs), `auth/` (OAuth 2.0 + PKCE + Tink token store), `scraper/` (RSS & HTML/JSON-LD parsers), `settings/` (`UserPreferencesStore`), `update/` (GitHub Releases self-updater), `repository/` (catalog, detail, library, downloads, upload resolution, backup/restore, search ranking).
  * `domain/model/` — UI-agnostic domain models (`GameSummary`, `GameDetail`, `BrowseSort`, `BrowsePriceFilter`, etc.).
  * `feature/` — `browse/`, `detail/`, `library/`, `downloads/`, `auth/` (Account, Settings, `LicensesScreen`), `navigation/` (`KitschApp`, `KitschNavKey`, `TopLevelBackStack`, `AppThemeViewModel`, `AppUpdateDialog`), `onboarding/` (`PermissionsOnboardingScreen`).

---

## 2. Non-Negotiable Architecture Rules
* **Zero WebViews:** Never introduce `android.webkit.WebView`. Use native HTTP (`OkHttp`/`Retrofit`) + `Jsoup` for data, and `androidx.browser.customtabs.CustomTabsIntent` strictly for OAuth 2.0 login, paid game checkout, and external release pages.
* **No Bulk Detail Scraping:** Never fetch individual game HTML pages for items shown in a list or grid. Game detail HTML/JSON-LD must only be fetched lazily when opening a game's Detail screen and cached in Room (6-hour TTL). Extracted page themes are cached alongside details so Library card recoloring works offline.
* **UDF / MVI Only:** Every screen must observe a single immutable `StateFlow<UiState>` from a `@HiltViewModel` and dispatch user intents via a sealed `UiEvent`. Never call repositories, DAOs, or parsers directly from Composables.
* **Single Source of Truth:** Room (`installed_games`, `download_tasks`, `game_details`) and DataStore (`UserPreferencesStore`) own persistent state. Keep UI state derived from Flows.

---

## 3. Security & Secret Hygiene
* **No Hardcoded Secrets:** Never hardcode `ITCH_OAUTH_CLIENT_ID`, signing keystores, keystore passwords, or personal API keys in source or build files; read `ITCH_OAUTH_CLIENT_ID` from `local.properties` / environment variables only.
* **OAuth 2.0 + PKCE:**
  * Always use SHA-256 PKCE (`S256`) and a `SecureRandom` `state` parameter with `https://itch.io/user/oauth` and `https://api.itch.io/oauth/token` (`POST` form exchange).
  * Clear `intent.data = null` in `MainActivity` immediately after capturing an OAuth callback URI so Activity recreation cannot replay it.
  * Store tokens only in Tink-encrypted DataStore (`EncryptedAuthTokenStore` using Android Keystore `AES256_GCM`), excluded from cloud backup and device transfer (`backup_rules.xml`, `data_extraction_rules.xml`).
* **Scoped Auth & Safe Inputs:**
  * `AuthHeaderInterceptor` must only attach the `Authorization` header to `api.itch.io` requests — never leak it to CDN redirects, game pages, or GitHub.
  * Use `OutlinedSecureTextField` (with `TextObfuscationMode.RevealLastTyped`) for personal API key input and clear the field immediately on submit.
  * Keep OkHttp logging disabled in release builds (`Level.NONE` in release, `Level.BASIC` in debug only).
* **No Cleartext Traffic:** Never leave `android:usesCleartextTraffic="true"` in `AndroidManifest.xml`.

---

## 4. Jetpack Compose, Material 3 Expressive & Adaptive UI
* **Material 3 Only:** Never import `androidx.compose.material.*` (Material 2). Use `androidx.compose.material3.*` (1.5.0+ Expressive) exclusively.
* **Theme, Contrast & Motion:**
  * Use `MaterialExpressiveTheme` and `MaterialTheme.motionScheme`. Avoid hardcoded raw colors or custom easing curves when Material 3 color roles and motion tokens exist.
  * Any custom/game-page color scheme must maintain accessible contrast (covered by `ThemeContrastTest`).
  * Keep top app bar headers matched to `MaterialTheme.colorScheme.surface` (only the bottom navigation bar / rail uses `surfaceContainer`).
* **Modern Compose APIs:**
  * Use `TextFieldState` overloads for `TextField` / `OutlinedTextField` / `OutlinedSecureTextField` / `SearchBar` instead of deprecated `value` + `onValueChange`.
  * Use `PullToRefreshBox` with `PullToRefreshDefaults.LoadingIndicator` for refreshable feeds.
  * Use `LinearWavyProgressIndicator` for active download progress.
  * Support edge-to-edge (`enableEdgeToEdge()`) and respect `WindowInsets` on every screen.
* **Navigation 3 & Adaptive Layouts:**
  * Use `androidx.navigation3` (`KitschNavKey`, `TopLevelBackStack`, `NavDisplay`, `ListDetailSceneStrategy`). Never use legacy Navigation 2 string routes.
  * Keep top-level tab switches instantaneous (`EnterTransition.None`); use short fades (`120ms` / `80ms`) for sub-screens (`Detail`, `Licenses`).
  * Preserve `configChanges` and `windowSoftInputMode="stateAlwaysHidden|adjustResize"` on `MainActivity` so rotating to landscape never auto-opens the keyboard or drops scroll/navigation state.
* **UX & Copy:**
  * Keep UI copy concise and human (avoid technical jargon — e.g. `"Download"`, not `"Download APK"`).
  * Avoid layout shifts on floating controls (match pill heights to `56.dp` M3 FAB height) and ensure scroll-to-top visibility conditions are strictly monotonic (`firstVisibleItemIndex > 0 || firstVisibleItemScrollOffset > 300`).
  * Open-source licenses are auto-generated by AboutLibraries into `R.raw.aboutlibraries` and loaded via `produceLibraries(R.raw.aboutlibraries)` (R8-safe, never by string name).

---

## 5. itch.io API, RSS & Parsing Guardrails
* **RSS Feed Quirks (`RssCatalogParser`):**
  * Strip leading zero-width spaces (`\u200B`) and BOM (`\uFEFF`) from titles.
  * Never combine `/top-rated/` (or other sort segments) with arbitrary `/tag-{slug}` — itch.io returns HTTP 403. Omit the sort segment when filtering by user tags.
  * Exception: `/tag-no-ai` ("No generative AI was used" disclosure filter) is supported alongside all sort modes, price filters, tags, and NSFW feeds.
  * Never combine `/on-sale/` with `/free/` or `/store/` in the URL (itch.io returns 0 items). Always enforce `BrowsePriceFilter` client-side in `CatalogRepository.fetchBrowsePage` as well (since `/newest/store/` can include `$0.00` items).
* **NSFW Content Gate:**
  * Enabling `allowNsfwContent` requires an explicit 18+ confirmation dialog in `AuthScreen`.
  * When enabled, fetch SFW and NSFW feeds in parallel and interleave deduplicated results.
* **HTML / JSON-LD Parsing (`GameDetailHtmlParser`):**
  * Always use Jsoup DOM selectors — never regex — for HTML parsing.
  * Handle missing JSON-LD `offers` gracefully (free games omit `offers`).
  * Select `[data-game_id]` when parsing HTML game cards (attribute order varies across pages).
* **Rate-Limit Safety:**
  * Send a descriptive `User-Agent` header and respect `429 Too Many Requests` with exponential backoff (`UserAgentAndBackoffInterceptor`).
  * Run library update checks sequentially (not as a burst of parallel requests) and reflect per-game checking state in the UI.

---

## 6. Downloads, APK Installer, Library & Self-Update
* **Serialized Install Queue (`ApkInstaller`):**
  * Only one `PackageInstaller.Session` may be active at a time. Serialize all installs through `ApkInstaller`'s FIFO queue (`Mutex` + `isStartingSession` guard) and abandon orphaned `mySessions` before creating a new session so concurrent downloads never swallow prompts or resurface stale installers.
  * Always check `canRequestPackageInstalls()` before starting a session.
  * On `STATUS_PENDING_USER_ACTION`, delegate to `ApkInstaller.onPendingUserAction(...)` and launch the confirmation `Intent` from `AppForegroundTracker.currentResumedActivity` **without** `FLAG_ACTIVITY_NEW_TASK` (or hold it until `MainActivity` resumes) to avoid Android 10+ BAL blocks and stale task-stack collisions.
  * Always advance the queue via `ApkInstaller.onSessionFinished(sessionId)` in both `InstallResultReceiver` (`STATUS_SUCCESS` / `STATUS_FAILURE*`) and `PackageInstaller.SessionCallback.onFinished`.
* **Storage, Archives & Install Detection:**
  * Stream downloads to internal app storage (`context.filesDir/apks/`); never use public external storage.
  * Unpack ZIP-wrapped APKs via `ApkArchiveExtractor` before installation and clean up APKs after install when `deleteApkAfterInstall` is enabled.
  * Check `installedGameDao` *before* upserting in `InstallResultReceiver` so `InstallOutcome.Success.isUpdate` is accurate and fresh installs never trigger "Updated" toasts.
  * Compute installed game sizes from actual on-device APK/split/native-lib/oat files (`LibraryRepository.getInstalledPackageSizeBytes`) without requesting extra storage permissions.
* **App Self-Update (`AppUpdateRepository`):**
  * Check GitHub Releases (`BuildConfig.GITHUB_REPO`) and verify the downloaded APK's package name matches `context.packageName` before calling `installSelfUpdateApk`.
  * Keep the `internal constructor` testable with mock OkHttp interceptors without altering production Hilt injection.
* **Onboarding Versioning:**
  * Permissions onboarding (`PermissionsOnboardingScreen`) is gated by `UserPreferences.CURRENT_PERMISSIONS_ONBOARDING_VERSION`. Only bump this constant when a release introduces new permissions that require re-prompting existing users.

---

## 7. Release & Verification Checklist
* **Before Completing Any Task:**
  1. Run `:app:testDebugUnitTest` — all unit tests (parsers, PKCE, contrast, archive extraction, upload resolver, backup/restore, search ranker, version comparator, app update repository) must pass.
  2. Run `:app:assembleDebug` — project must compile cleanly with zero unresolved references.
* **Before Tagging a Release (`release` build):**
  * Release builds enable R8 (`isMinifyEnabled = true`, `isShrinkResources = true`). Keep `proguard-rules.pro` updated for any new reflection/serialization types and smoke-test the signed release APK on a real device before publishing.
