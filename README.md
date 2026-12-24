# skipper-java

Java test-gating framework powered by Google Sheets. Part of the [Skipper](https://github.com/get-skipper) ecosystem.

Disable specific tests remotely — no code changes needed. Tests are skipped when a future `disabledUntil` date is set in a shared Google Spreadsheet.

## Packages

| Artifact | Framework | Description |
|----------|-----------|-------------|
| `io.getskipper:skipper-core` | — | Core Google Sheets client, resolver, and writer |
| `io.getskipper:skipper-junit4` | JUnit 4 (Android unit tests) | `SkipperRule` |
| `io.getskipper:skipper-android` | Android instrumented tests | `SkipperRule`, fed by `SkipperCli` on the build machine |
| `io.getskipper:skipper-junit5` | JUnit 5 | `LauncherSessionListener` + `ExecutionCondition` |
| `io.getskipper:skipper-testng` | TestNG | `ISuiteListener` + `ITestListener` |
| `io.getskipper:skipper-cucumber` | Cucumber JVM | `ConcurrentEventListener` plugin |
| `io.getskipper:skipper-playwright` | Playwright for Java | Extension + base class |

Published to [GitHub Packages](https://github.com/orgs/get-skipper/packages).

## Spreadsheet Schema

| Column | Type | Description |
|--------|------|-------------|
| `testId` | string | Unique test identifier |
| `disabledUntil` | date (YYYY-MM-DD) | Empty or past = runs; future = skipped |
| `notes` | string | Free text, ignored by Skipper |

## Usage — JUnit 5

Add to your `build.gradle.kts`:

```kotlin
repositories {
    maven {
        url = uri("https://maven.pkg.github.com/get-skipper/skipper-java")
        credentials {
            username = System.getenv("GITHUB_ACTOR")
            password = System.getenv("GITHUB_TOKEN")
        }
    }
}

dependencies {
    testImplementation("io.getskipper:skipper-junit5:1.5.1")
}
```

Enable auto-detection in `src/test/resources/junit-platform.properties`:

```properties
junit.extensions.autodetection.enabled=true
```

Set environment variables:

```bash
SKIPPER_SPREADSHEET_ID=your-spreadsheet-id
GOOGLE_CREDS_B64=$(base64 -i service-account.json)   # or SKIPPER_CREDENTIALS_FILE=./service-account.json
SKIPPER_SHEET_NAME=your-sheet-name
```

Run:

```bash
./gradlew test
```

### Keyless CI (Workload Identity Federation)

A service-account key is a long-lived credential. In GitHub Actions you can avoid storing one: set up
[Workload Identity Federation](https://github.com/google-github-actions/auth#preferred-direct-workload-identity-federation),
let the service account be impersonated, and pass a short-lived token in `SKIPPER_ACCESS_TOKEN`.
When it is set it replaces the key (no `GOOGLE_CREDS_B64` or credentials file needed).

```yaml
permissions:
  contents: read
  id-token: write
steps:
  - id: auth
    uses: google-github-actions/auth@v2
    with:
      workload_identity_provider: projects/<number>/locations/global/workloadIdentityPools/<pool>/providers/<provider>
      service_account: <name>@<project>.iam.gserviceaccount.com
      token_format: access_token
      # .../auth/spreadsheets.readonly is enough for read-only runs
      access_token_scopes: https://www.googleapis.com/auth/spreadsheets
  - run: ./gradlew test
    env:
      SKIPPER_SPREADSHEET_ID: ${{ secrets.SKIPPER_SPREADSHEET_ID }}
      SKIPPER_ACCESS_TOKEN: ${{ steps.auth.outputs.access_token }}
```

## Usage — JUnit 4 and Android unit tests

For plain JUnit 4 and Android local unit tests (`src/test`, Robolectric included). For instrumented tests (`src/androidTest`) see the next section.

```kotlin
dependencies {
    testImplementation("io.getskipper:skipper-junit4:1.5.1")
}
```

Add the rule to each test class (or to a shared base class):

```java
@Rule public SkipperRule skipper = new SkipperRule();
```

```kotlin
@get:Rule val skipper = SkipperRule()
```

Configure it with the same `SKIPPER_*` environment variables as JUnit 5. The working directory of an Android unit test is the module directory, so pass `SKIPPER_CREDENTIALS_FILE` as an absolute path. Gradle does not treat the spreadsheet as a test input: use `--rerun-tasks` or `outputs.upToDateWhen { false }` if the test task must run again after a sheet change.

Test IDs are the same as JUnit 5, `.java` suffix included, also for Kotlin classes:

```
com/example/AuthTest.java > AuthTest > shouldLogin
```

Limits:

- The report and the sync run in a JVM shutdown hook. Run sync with a single test JVM (`maxParallelForks = 1`, the default).
- `@Ignore` tests never reach the rule, so sync sees them as removed: with `SKIPPER_SYNC_ALLOW_DELETE=true` their rows are deleted.
- `@BeforeClass` and `@ClassRule` still run when every test of the class is disabled.

## Usage — Android instrumented tests

The device never reads the spreadsheet, so no credentials end up in an APK:

1. before the build, `SkipperCli export` reads the sheet on the build machine and writes the disabled tests into a resource of the test APK;
2. on the device, `io.getskipper.android.SkipperRule` skips them;
3. optionally, `SkipperCli sync` adds the tests found in the Gradle test results to the sheet.

Copy the Gradle block from [`examples/android-instrumented`](examples/android-instrumented/app/build.gradle.kts) into your app module, then add the rule to your test classes:

```java
@Rule public SkipperRule skipper = new SkipperRule();
```

```kotlin
@get:Rule val skipper = SkipperRule()
```

```bash
./gradlew connectedDebugAndroidTest                    # export runs automatically
SKIPPER_MODE=sync ./gradlew skipperSync                # after the tests
```

The `SKIPPER_*` variables are those of the other integrations; test IDs match JUnit 4 and 5. Gradle passes them to `SkipperCli` through its daemon: use `--no-daemon` in CI.

Limits:

- The test APK holds the state of the sheet at build time: rebuild to pick up changes.
- Sync adds every test in the results, also those of classes without the rule, which cannot be disabled. Use the rule in all instrumented classes.
- With `SKIPPER_SYNC_ALLOW_DELETE=true`, sync deletes every row not found in the results, including unit tests sharing the sheet tab. Use a tab of their own for instrumented tests.

## Usage — TestNG

```kotlin
dependencies {
    testImplementation("io.getskipper:skipper-testng:1.5.1")
}
```

In `testng.xml`:

```xml
<listeners>
  <listener class-name="io.getskipper.testng.SkipperListener"/>
</listeners>
```

## Usage — Cucumber JVM

```kotlin
dependencies {
    testImplementation("io.getskipper:skipper-cucumber:1.5.1")
}
```

In `@CucumberOptions`:

```java
@CucumberOptions(plugin = {"io.getskipper.cucumber.SkipperPlugin"})
```

## Usage — Playwright

```kotlin
dependencies {
    testImplementation("io.getskipper:skipper-playwright:1.5.1")
    testImplementation("com.microsoft.playwright:playwright:1.44.0")
}
```

Extend `SkipperPlaywrightTest`:

```java
class LoginTest extends SkipperPlaywrightTest {
    @Test
    void shouldLogin() {
        page.navigate("https://example.com/login");
        // ...
    }
}
```

## Quarantine report

`skipper-report.json` includes where the skip list came from (`source`: `api`, `cache` or
`fail-open`), the suppressed tests (`tests`), those that run again from today (`expiredToday`) and,
when `SKIPPER_STALE_DAYS` is set, those expired longer than that (`stale`).

Optional spreadsheet columns `owner`, `issue` and `reason` are listed per test; rename them with
`ownerColumn`, `issueColumn` and `reasonColumn` on the `SkipperConfig` builder.

`SKIPPER_MAX_QUARANTINE_DAYS` warns when a date is further away than that many days; with
`SKIPPER_MAX_QUARANTINE_FAIL=true` the run fails instead. Both are off by default.

## Credential variables

Every Skipper port and [`doctor`](https://github.com/get-skipper/doctor) use the same names. Some integrations read them on their own; where configuration is written in code, pass these variables to it.

| Variable | Value |
|---|---|
| `SKIPPER_SPREADSHEET_ID` | Spreadsheet ID |
| `SKIPPER_CREDENTIALS_FILE` | Path to the service-account JSON file (local development) |
| `GOOGLE_CREDS_B64` | Base64-encoded service-account JSON (CI secrets) |
| `SKIPPER_ACCESS_TOKEN` | Pre-issued OAuth access token; replaces the service-account key |
| `SKIPPER_SHEET_NAME` | Sheet tab name |

## Sync Mode

Run with `SKIPPER_MODE=sync` to reconcile the spreadsheet after each test run. Run sync from a single job: parallel jobs (matrix shards) can still race on the sheet, although Skipper re-reads it right before writing.
- New test IDs are appended with empty `disabledUntil` (enabled by default)
- Test IDs no longer present in the suite are removed

```bash
SKIPPER_MODE=sync ./gradlew test
```

## Test ID Format

```
com/example/AuthTest.java > AuthTest > shouldLogin
```

Derived from the fully-qualified class name and method name.

## License

MIT
