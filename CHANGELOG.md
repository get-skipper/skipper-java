# Changelog

All notable changes to this project will be documented in this file.

The format is based on [Keep a Changelog](https://keepachangelog.com/en/1.1.0/),
and this project adheres to [Semantic Versioning](https://semver.org/spec/v2.0.0.html).

## [Unreleased]

## [1.6.0] - 2026-12-24

### Fixed

- Sync no longer appends to the primary sheet a test ID that is already listed in a reference sheet.

### Added

- The report shows where the skip list came from (`source`), lists suppressed tests with the optional `owner`, `issue` and `reason` columns, and adds `expiredToday` and `stale` (`SKIPPER_STALE_DAYS`).
- `SKIPPER_MAX_QUARANTINE_DAYS` / `SKIPPER_MAX_QUARANTINE_FAIL` limit how long a test can be quarantined.
- Sheets reads are retried up to 3 times on 429, 500, 502, 503 and 504, honouring `Retry-After`, otherwise with exponential backoff and jitter; each retry is logged with `SKIPPER_DEBUG`. Writes are never retried.

## [1.5.1] - 2026-12-23

### Changed

- Updated dependencies: google-auth-library, google-http-client 2.x, Jackson,
  JUnit 5.14, TestNG, Cucumber 7.34 and Playwright.

## [1.5.0] - 2026-12-22

### Added

- `skipper-junit4`: `SkipperRule` for JUnit 4 and Android local unit tests.
- `skipper-android` and `SkipperCli` (export and sync): Android instrumented tests. See `examples/android-instrumented`.

## [1.4.0] - 2026-12-15

### Added

- `SKIPPER_ACCESS_TOKEN`: a pre-issued OAuth access token (e.g. from GitHub OIDC + Workload Identity Federation) replaces the service-account key, so CI needs no stored credential. See the README.

## [1.3.2] - 2026-12-15

### Security

- Read-only runs request the `spreadsheets.readonly` scope: the full `spreadsheets` scope is requested only when `SKIPPER_MODE=sync` (and always by `SheetsWriter`). A Viewer share is enough for read-only mode (#9).

## [1.3.1] - 2026-12-15

### Fixed

- A malformed `disabledUntil` no longer disables quarantine for the whole suite: the bad row is kept as enabled and an always-printed warning names the row and sheet; valid rows still apply (#7).
- The disk cache (`.skipper-cache.json`) is keyed by spreadsheet, sheet and reference sheets; a cache for another configuration, or an old file without a key, is ignored (#8).
- Sync re-reads the sheet right before writing and recomputes the ids to append and the row indexes to delete, so a concurrent change no longer duplicates or deletes the wrong row (#11). Run sync from a single job.

## [1.3.0] - 2026-11-11

### Changed

- `SkipperResolver.initialize()` now returns a `SkipperResolver.Source` (`API`, `CACHE` or `FAIL_OPEN`) telling where the test entries came from.

### Fixed

- Cache fallback and fail-open messages are now always printed as warnings (not only with `SKIPPER_DEBUG=true`) and include the underlying error (#6).
- The JUnit 5, TestNG, Cucumber and Playwright integrations no longer log "Skipper initialized" when the spreadsheet could not be loaded (#6).
- Removed the duplicated `[skipper] [skipper]` prefix from some log messages.

## [1.2.0] - 2026-04-20

### Added

- **Quarantine debt CI summary** (`SkipperReporter`): at the end of every test run Skipper emits a structured quarantine report automatically — no extra configuration needed.
  - Markdown summary is appended to `GITHUB_STEP_SUMMARY` when the env var is set; otherwise it is printed to stdout.
  - `skipper-report.json` is always written to the working directory for archiving and downstream tooling.
  - Report includes: currently suppressed test count, tests expiring within 7 days, tests re-enabled this run (expired suppressions), and quarantine-days of debt (Σ `disabledUntil − today` across all active suppressions).
- `QuarantineReport` record in `skipper-core` — the data model for the above report.
- `SkipperReporter` class in `skipper-core` — builds and emits the report; callable independently from custom listeners.

## [1.1.0] - 2026-04-10

### Added

- **Fail-open mode** (`SKIPPER_FAIL_OPEN`, default `true`): when the Sheets API is unreachable and no valid cache exists, all tests run instead of the process crashing.
- **Disk cache** (`SKIPPER_CACHE_FILE`, default `.skipper-cache.json`): successful fetches are persisted to disk and used as a fallback within the TTL window.
- **Cache TTL** (`SKIPPER_CACHE_TTL`, default `300` seconds): configures how long a cached snapshot is considered valid.
- **Safe sync** (`SKIPPER_SYNC_ALLOW_DELETE`, default `false`): `SheetsWriter.sync()` detects orphaned rows and logs a warning; actual deletion requires explicit opt-in via the env var. Rows are removed via a single `batchUpdate` in reverse-index order.
- 9 unit tests for date parsing in `SheetsClientDateParsingTest`.
- 5 unit tests for cache semantics in `SkipperResolverCacheTest` (write/read round-trip, missing file, expired TTL, fail-open).

### Changed

- **Strict date parsing** (`SheetsClient`): only `YYYY-MM-DD` is accepted; any other format now throws `IllegalArgumentException` with the row number and sheet name, so bad spreadsheet data fails loudly at startup rather than silently mid-run.
- The `disabledUntil` expiry instant is now the start of the *following* UTC day (`date + 1 day` at midnight UTC), making the disable-until boundary timezone-independent across all CI runners.

### Removed

- Multi-format date fallback parsers in `SheetsClient` (replaced by strict `YYYY-MM-DD` parsing).

### Fixed

- Broken Javadoc `@link` reference in `SkipperResolver`. ([6288d76](https://github.com/get-skipper/skipper-java/commit/6288d76))

## [1.0.0] - 2026-03-19

### Added

- Initial release of the Skipper Java SDK.
- `skipper-core`: Google Sheets client (`SheetsClient`), test-gate resolver (`SkipperResolver`), and spreadsheet sync writer (`SheetsWriter`).
- `skipper-junit5`: `LauncherSessionListener` + `ExecutionCondition` integration.
- `skipper-testng`: `ISuiteListener` + `ITestListener` integration.
- `skipper-cucumber`: `ConcurrentEventListener` plugin for Cucumber JVM.
- `skipper-playwright`: extension and base class (`SkipperPlaywrightTest`) for Playwright for Java.
- Support for `SKIPPER_MODE=sync` to reconcile the spreadsheet after each test run.
- Support for credentials via `GOOGLE_CREDS_B64` (base64-encoded JSON) or `SKIPPER_CREDENTIALS_FILE` (file path).

[1.6.0]: https://github.com/get-skipper/skipper-java/compare/v1.5.1...v1.6.0
[1.3.1]: https://github.com/get-skipper/skipper-java/compare/v1.3.0...v1.3.1
[1.3.0]: https://github.com/get-skipper/skipper-java/compare/v1.2.0...v1.3.0
[1.2.0]: https://github.com/get-skipper/skipper-java/compare/v1.1.0...v1.2.0
[1.1.0]: https://github.com/get-skipper/skipper-java/compare/v1.0.0...v1.1.0
[1.0.0]: https://github.com/get-skipper/skipper-java/releases/tag/v1.0.0
