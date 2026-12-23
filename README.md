<img src="branding/anddive.png" width="112" alt="AndDive app icon">

# AndDive

AndDive is an Android assistant that can run language models on your phone and use Android accessibility controls to carry out tasks. It is an independent fork of [PokeClaw](https://github.com/agents-io/PokeClaw).

**Primary developer** [C.Bharatisenthil Kumar](ABOUT_ME.md) · [Report an issue](https://github.com/TechnoNeoEngineering/AndDive/issues) · [Releases](https://github.com/TechnoNeoEngineering/AndDive/releases)

## Using AndDive

Choose a local model in Settings and download it before starting a local task. Model downloads are separate from the APK. Android accessibility access lets the app read screen content and perform gestures. Enable it only when you want to use those features. Review the destination and content before sending messages or sharing logs.

## Building from source

Use JDK 17 and Android SDK 36. Run `./gradlew :app:assembleDebug` to build a debug APK. A debug signature cannot update a differently signed installation. Keep release signing keys and passwords outside this repository.

The source tree contains the AndDive branding changes to upstream. The separately prepared V1-based APK also retains the existing Local GPU Test v1.8 customizations. Building this tree alone does not reproduce those binary patches.

### v0.0.1

- Introduces AndDive branding, a new icon and a developer page.
- Directs repository, issue and release checks to TechnoNeoEngineering/AndDive.
- Uses Android application ID `tech.agnisystems.anddive` and version code 36. This installs separately from Local GPU Test. Settings, app-private model files and permissions do not transfer automatically.

## Credits and license

Based on PokeClaw by agents.io, copyright 2026. AndDive is independently maintained and is not endorsed by upstream. See [LICENSE](LICENSE), [NOTICE](NOTICE) and [changes](CHANGES-ANDDIVE.md). Model downloads and third-party dependencies may carry separate terms.
