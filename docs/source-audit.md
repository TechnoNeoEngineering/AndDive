# AndDive source audit · 24 December 2026

**Full parity remains open.** The source builds independently. A repeated tap
can still dispatch twice, and some reference behaviors differ. This review
keeps application logic at e02e1d2.

## Scope and evidence

Local main bbbfb8c → 6949521 (runtime and UI) → e02e1d2 (gold artwork).
The comparison covers 92 changed files. No APK, Smali or DEX inputs are
tracked. The local origin/main tracking ref pointed at e02e1d2 during review.
Remote state was not refreshed.

The [migration guide](anddive-runtime.md) identifies AndDive-Icon.apk by
SHA-256. The matching APK's classes6.dex was byte-identical to the local
Smali build output (SHA-256
`077d0892cb8c66dbf9ff08df8abcb744b26b3bd592b3484faf09d568fb85e431`).
Compared helper definitions, selected call sites, manifest wiring, JNI
payloads and generated resources. To repeat the compiled helper inventory run

```sh
python3 scripts/compare-reference.py /path/to/AndDive-Icon.apk app/build/outputs/apk/debug/AndDive.apk
```

29 of 30 top-level dive helper names survive. AppTitle.kt implements the
remaining Brand version suffix and title for chat, splash and settings.
Classes under local.gputest were redistributed across routing, model and UI
code. Class presence cannot show that control flow or UI behavior matches.

## Findings

1. **Duplicate actions** — Policy.java lines 129–139 permits two identical
   consecutive actions, even on an unchanged screen. Guard.execute calls the
   registry both times. A fake TapTool counted two invocations for one intended
   tap. Run `bash scripts/check-duplicate.sh` after the JVM tests with
   ANDROID_HOME set. This separate acceptance check currently fails. It also
   runs on manual dispatch of the build workflow after the debug artifact is
   saved. The existing repeatedActionsStop test checks the third request.
   Batch recipient deduplication cannot prevent every duplicate tool action.
2. **YouTube aliases** — The reference calls Routes.app in TaskShortcuts
   and OpenAppTool for local requests, mapping m.orp.android.youtube and
   m.orp.android.youtube.youtube to app.morphe.android.youtube. Policy.alias
   repairs a malformed tool name, but Policy.resolve lacks those two package
   aliases. Guard.mismatch can reject the request. Standard YouTube and
   Morphe search, ad exclusion, ranking, fresh result checks and media or
   player evidence are present in Video.java. A matching title alone cannot
   prove playback on a real device.
3. **Session lifecycle** — The reference uses Locks.schedule for delayed warm
   loading and Recovery.defer for loads during an active task. Those methods
   remain without corresponding chat callers. ChatSessionController now
   allocates on demand, skips resume during tasks and closes conversations on
   pause. Sessions.kt queues native ownership, rejects conflicts and defers
   close during send. Check real Chat → Task → Chat handoff, restored context
   and latency with an in-flight inference.
4. **Messaging** — Batch.START and END accept WhatsApp and Telegram for
   explicit Auto send. Clients, Sms, Composer and SmsControls support the
   Messages flow and SMS/RCS controls. RCS availability and transport depend
   on the messaging app. No equivalent explicit SMS/RCS batch Auto send was
   found. A send tap does not prove delivery.
5. **UI** — ChatScreen.kt has light/dark highlights, status colors, selection
   and Copy all with transcript roles, model and tool summaries. Compose
   selection replaces the reference OutputClick → LocalUI.edit temporary
   editor. Verify contrast, clipping, individual selection and clipboard
   output at multiple font sizes.

## Other coverage

| Area | Evidence | Remaining verification |
| --- | --- | --- |
| LiteRT-LM | 0.10.0 → 0.21.0. Both arm64-v8a and x86_64 liblitertlm_jni.so match the Icon APK byte for byte. | Real model load, inference, GPU driver stability and fallback |
| CPU, GPU and RAM | EngineHolder and LocalModelRuntime use Manager and Sessions. Adaptive GPU uses 4096. Explicit 8192 overrides it. Adaptive CPU tasks use 8192. CPU chat drops to 4096 for a large model or low free RAM. | Cooldown, forced modes, low-memory release and sustained load |
| Accessibility and power | ClawAccessibilityService, Locks and Pulse track service connection, await rebind and provide settings recovery. Power uses renewable 90 s leases capped at 30 min. ManualLockService has separate controls. | Disconnect, notification permissions, rebind, Stop and lock release on device. Settings recovery requires user action. |
| Launcher | Visually checked the gold robot coin. GenerateIcons.java reproduced all 36 PNGs from branding/anddive.jpg across six densities. Both adaptive XML resources reference foreground and monochrome layers. | OEM masks, themed icons and notification rendering |

## Device regression run

Use only an isolated test device prepared for this debug signature. Enable
AndDive accessibility, configure one supported local model for GPU, choose
two uniquely named launchable apps and prepare YouTube with test content.
Provide at least 20 controlled search terms separated by a pipe in QUERIES.
The suite opens other apps and plays videos. It sends no messages.

```sh
./gradlew :app:connectedDebugAndroidTest \
  -Pandroid.testInstrumentationRunnerArguments.anddiveDevice=yes \
  -Pandroid.testInstrumentationRunnerArguments.labels=Settings,Calculator \
  "-Pandroid.testInstrumentationRunnerArguments.queries=$QUERIES"
```

DeviceRegressionTest skips its hardware cases without opt-in. It exercises
100 alternating launches with single-attempt native leases, 20 GPU cold
initializations, a 95% verified playback threshold and single dispatch
indicators per launch and video selection. The Stop probe checks synchronous
main-thread acknowledgement under 200 ms using a synthetic running task.
Measure actual button-to-frame latency and cancellation during native work
separately. Counts of callback events are proxies for physical actions.
Verify actual sends only with authorized test accounts. Review the
[migration checklist](anddive-runtime.md) before distributing a release.

## Local results

* The unmodified baseline built and passed 64 JVM tests. The reviewed build
  passed 69 with zero skipped, errors or failures, including five new tests.
  The independent duplicate-action probe failed twice with two dispatches.
* Two clean builds with JDK 21, Gradle 9.3.1, Android 36.1, Build Tools
  36.0.0, a native ARM aapt2 and the same debug keystore produced identical
  bytes in a tracked-source export and the workspace. An earlier incremental
  build had different DEX output. Use a clean build for hash comparison.
  Debug SHA-256 is
  `5c96809d330488264ea8006f96e536df06b98ba7d1b8936bb66a01abed7d059f`.
  Both builds compiled the instrumentation APK. Neither ran on a device.
* apksigner and aapt2 verified the debug APK signature and identity
  tech.agnisystems.anddive, 0.0.1 (36). The local aapt2 reported package
  lookup diagnostics during linking. All 1,029 distinct flagged resource IDs
  were present in the final resource dump. Check rendering on a handset.
* Compared with the separately signed AndDive-Gold-Icon.apk (SHA-256
  `f87f127dcd940a80653d4ba8ec4c616eadb47c969e0b03fe62e4e8d3a68dceb9`),
  all ZIP payloads matched byte for byte except classes16.dex. Its string
  differences include the removed VERSION_INFO and BUILD_FINGERPRINT fields.
  The signing certificates differ. No in-place upgrade was tested.
* Shell syntax checks and local workflow YAML parsing passed. The signing
  preflight rejected missing credentials. Hosted Actions, release signing,
  minification, live service recovery, message delivery, native session
  switching and end-to-end Stop latency remain unverified.
