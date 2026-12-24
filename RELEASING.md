# Building and signing AndDive

Use JDK 21, the committed Gradle 9.3.1 wrapper, Android platform 36.1
and Build Tools 36.0.0. The wrapper checks the distribution SHA-256.
Set ANDROID_HOME to the SDK directory. On a Linux Android build host run

```sh
sdkmanager 'platforms;android-36.1' 'build-tools;36.0.0'
./gradlew --no-daemon :app:clean :app:assembleDebug :app:testDebugUnitTest :app:assembleDebugAndroidTest
bash scripts/verify-apk.sh debug
```

On an Android ARM host use a native aapt2 and pass
`-Pandroid.aapt2FromMavenOverride="$(command -v aapt2)"` to Gradle.
For verification on that host use the native aapt2 and apksigner on PATH
with `env -u ANDROID_HOME bash scripts/verify-apk.sh debug`.
Use `--offline` only with Gradle and all artifacts cached.

The APK and SHA256SUMS.txt are in app/build/outputs/apk/debug.
The build uses checked-in resources. Regenerate them with
`java -Djava.awt.headless=true scripts/GenerateIcons.java` from the root
when the square branding/anddive.jpg changes. Check the diff before committing.
The build no longer writes a timestamp or builder account into the source tree.
Record the Git revision with the artifact. Different debug keys, JDKs,
SDK tools and dependency caches can change the signed APK hash.

## Promotion

Use development for changes. Review the [source audit](docs/source-audit.md)
and run the device suite before promoting a candidate to stable by reviewed
pull request. The debug and emulator workflows target main, development
and stable. The emulator job checks startup only.

For hosted use, publish the branches and merge workflow files into the
default branch. Configure branch protection for stable, require the verification
job and review, and restrict the release environment to stable with required
reviewers. These are GitHub settings outside this checkout.

## Signing

The existing Icon and Gold Icon APKs share this public SHA-256 certificate digest

```
ea47cd4378842bfa7a14e3f2b3f30a7eb6fb90d7ac5a0b6e3998df584e9bb70a
```

Use the corresponding existing private key for compatible updates. Keep an
encrypted backup with controlled access. Never commit credentials or place
the keystore under the checkout. The default Android debug key cannot update this release.

### Local patch-signed debug builds

Only in a trusted checkout, set `anddive.usePatchKey=true` in the ignored
local.properties file to sign both debug APKs with the existing patch key.
The Gradle JVM reads `~/.android/anddive/patch.p12` and
`~/.android/anddive/debug.properties` (alias and password) outside the
checkout. Use owner-only permissions. A missing key or certificate mismatch
fails configuration. Remove the flag to restore the default Android debug
key. CI and other checkouts use the default unless explicitly opted in.

Keep patch-signed debug builds private. They remain debuggable and can
access existing app data when installed as an update. Do not run untrusted
build scripts under an account with access to signing credentials.

### Release builds

For local signing inject KEYSTORE_FILE (absolute external path),
KEYSTORE_PASSWORD, KEY_ALIAS and KEY_PASSWORD from a secret manager into
the process environment. Run

```sh
./gradlew --no-daemon --no-configuration-cache :app:assembleRelease
bash scripts/verify-apk.sh release
```

Distribute only after verification succeeds. The script checks the manifest,
Android signature and expected certificate, then writes SHA256SUMS.txt beside
app/build/outputs/apk/release/AndDive.apk.

For Actions set four **release environment secrets** named ANDROID_KEYSTORE_B64,
ANDROID_KEYSTORE_PASSWORD, ANDROID_KEY_ALIAS and ANDROID_KEY_PASSWORD.
Base64 is transport encoding. Keep its value private. Manually dispatch
**Sign AndDive stable candidate** on stable. The job runs JVM tests, decodes
the key in the runner temp directory for a single step, removes it on exit
and uploads the verified APK and checksum. It does not create a public release.
Keep version 0.0.1, code 36 and application ID tech.agnisystems.anddive.
