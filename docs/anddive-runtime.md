# AndDive 0.0.1 source migration

The reference for this port is AndDive-Icon.apk, version code 36, SHA-256
`6232f1f524ee540ca54c923585fdb74826165477c40b57c17c195f194dfc0626`.
The starting Git revision is `bbbfb8c`. The application ID remains
`tech.agnisystems.anddive`. No original APK, decompiled dependency tree,
signing credentials, contact database or private phone logs are required.

## Where to make changes

| Area | Source and behavior |
| --- | --- |
| Commands | PipelineRouter passes complete requests to DefaultAgentService. Guard receives only the current request from TaskPromptEnvelope. Policy normalizes tool names, budgets retries and filters invalid replies. |
| Device actions | Launch and Chooser handle app selection. Pulse watches accessibility events. Flow compares screen content, reports failed actions and handles Enter and Tab. Video checks ranked YouTube results and playback. |
| Messaging | Batch, ChatAction and Messaging parse recipients and coordinate sending. Phone, Tg, Sms, Clients, Rules, Composer and related classes handle app-specific navigation, draft handling and recipient checks. A tapped Send button does not establish delivery. |
| Model runtime | EngineHolder, LocalModelRuntime and Sessions coordinate the native engine. Manager tracks model-specific retries and memory pressure. Focus, Changes and Recovery reduce task context. LocalModelManager lists installed custom models and uses the reference Gemma revisions. |
| UI | ChatScreen presents Chat and Task, selectable output, Copy all and status colours. ChatSessionController opens local chat on demand. SettingsActivity exposes memory, accessibility and manual CPU lock controls. |
| Lifecycle | ClawApplication initializes controls. ClawAccessibilityService reports events and connection state. Power bounds task wake locks. ManualLockService keeps the manual lock separate and exposes release through its notification. |

The Java and Kotlin helpers live under `app/src/main/java/dive`. The app
integration remains under `app/src/main/java/io/agents/pokeclaw` to keep
the upstream source namespace. Android uses the application ID for installation.

The project uses LiteRT-LM 0.21.0 via Gradle and Kotlin 2.4.0. The source
uses the library's public Kotlin API instead of patching JNI calls in an
already packaged app. Foreground notification permissions, model availability
and GPU driver support vary by device. GPU only disables CPU fallback.
A manual CPU lock can drain battery until released.

## Verification

Run `./gradlew :app:testDebugUnitTest`. The tests in
`app/src/test/java/dive/AndDiveTest.java` use synthetic inputs. They do
not exercise real contacts, accessibility services, native inference or
message delivery.

Before distributing a build, verify these behaviors on a test device.

1. Check the launcher, title spacing, dark and light output colours and Copy all.
   Verify that a date typed by the user stays intact when metadata is omitted.
2. Try both built-in models and one custom model. Check backend labels,
   GPU cooldown, switching modes, idle unload and recovery after a short context.
3. Switch away during a task, press Stop, and verify the foreground notification
   and task lock clear. Check manual lock release and accessibility reconnection.
4. Check app selection with one and multiple matches. Try ranked YouTube
   searches with ads present and verify actual playback.
5. With isolated test recipients, check exact names, duplicates, numbers,
   existing drafts, ambiguous headers and cancellation. Test auto send and
   recipient lists only with accounts authorized for those sends.

The source port has a different build pipeline from the reference APK.
Confirm behavioral parity on a device before treating it as a replacement.
