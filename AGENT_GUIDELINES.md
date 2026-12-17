# Agent Rules & Project Conventions

Follow these rules strictly for all code generation, refactoring, and debugging in this repository. Refer to `IMPLEMENTATION_PLAN.md` for full feature specifications and phased execution steps.

## 1. Non-Negotiable Architecture Rules
* **Zero WebViews:** Never introduce `android.webkit.WebView` anywhere in the codebase. Use native HTTP (`OkHttp`/`Retrofit`) + `Jsoup` for data, and `androidx.browser.customtabs.CustomTabsIntent` strictly for OAuth 2.0 login and paid game checkout.
* **No Bulk Detail Scraping:** Never fetch individual game HTML pages for items displayed in a list or grid. Game detail HTML/JSON-LD must only be fetched lazily when opening a specific game's Detail screen and cached in Room (6-hour TTL).
* **UDF / MVI Only:** Every screen must observe a single immutable `StateFlow<UiState>` from a `@HiltViewModel` and dispatch user intents via a sealed `UiEvent` / action method. Never call repositories or parsers directly from Composables.

## 2. Jetpack Compose & Material 3 Expressive Standards
* **Material 3 Only:** Never import `androidx.compose.material.*` (Material 2). Use `androidx.compose.material3.*` (1.5.0+ Expressive) exclusively.
* **Theme & Motion:** Always use `MaterialExpressiveTheme` and `MotionScheme.expressive()`. Do not hardcode raw hex colors or custom easing curves when Material 3 color roles (`MaterialTheme.colorScheme.*`) and motion tokens (`MaterialTheme.motionScheme.*`) exist.
* **Modern Compose APIs:**
  * Use `TextFieldState` overloads for `TextField` / `OutlinedTextField` / `SearchBar` instead of deprecated `value` + `onValueChange` signatures.
  * Use `PullToRefreshBox` with `PullToRefreshDefaults.LoadingIndicator` for refreshable feeds.
  * Use `LinearWavyProgressIndicator` for active APK download progress.
  * Support edge-to-edge (`enableEdgeToEdge()`) and respect `WindowInsets` on every screen.
* **Navigation 3:** Use `androidx.navigation3` (`NavKey`, `SnapshotStateList` back stack, `NavDisplay`, and `ListDetailSceneStrategy`). Do not use legacy Navigation 2 string-based routes (`NavHost` / `NavController`).

## 3. itch.io API & Parsing Guardrails
* **OAuth 2.0 + PKCE:** Always use SHA-256 PKCE (`S256`) with `https://itch.io/user/oauth` and `https://api.itch.io/oauth/token`. Store tokens only in encrypted `DataStore` (never `SharedPreferences` or plaintext files).
* **RSS Feed Quirks:**
  * Strip leading zero-width spaces (`\u200b`) from game titles.
  * Never construct a URL combining `/top-rated/` with `/tag-{slug}` (itch.io returns HTTP 403). Omit the sort segment when filtering by tag.
* **HTML / JSON-LD Parsing Quirks:**
  * Always use Jsoup DOM selectors—never regex—for HTML parsing.
  * When parsing JSON-LD (`<script type="application/ld+json">`), handle missing `offers` objects gracefully (free games omit `offers` rather than setting price to `0`).
  * If parsing HTML game cards, always select `[data-game_id]` because itch.io changes HTML attribute order between page 1 and pages 2+.
* **Rate-Limit Safety:** Include a descriptive `User-Agent` header on all HTTP requests and respect `429 Too Many Requests` with exponential backoff.

## 4. Android APK Installer Safety
* Always check `packageManager.canRequestPackageInstalls()` before starting a `PackageInstaller.Session`.
* Always verify `STATUS_PENDING_USER_ACTION` in the `BroadcastReceiver` and launch the provided confirmation `Intent` with `FLAG_ACTIVITY_NEW_TASK`.
* Never store downloaded APKs on public external storage; stream them to `context.filesDir/apks/` and clean up stale APKs after successful installation.

## 5. Verification Before Completing Any Task
Before marking a phase or task complete, always run:
1. `./gradlew testDebugUnitTest` (all parser, PKCE, and ViewModel unit tests must pass).
2. `./gradlew assembleDebug` (project must compile cleanly with zero unresolved references).