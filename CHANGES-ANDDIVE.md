# AndDive 0.0.1 changes

C.Bharatisenthil Kumar modified the upstream project at commit c9803b04eb15606df460c2eba1e5f2f364325b53.

The fork changes the project and application labels, version defaults, application ID, APK filename, status messages, web pages, localized resources, support links, release checks and developer credit. The launcher, notification and avatar artwork in the Android resources has been replaced. The upstream README was replaced with AndDive documentation. The original license, notices, source copyrights and Git history are retained.

The V1-derived build additionally includes prior local GPU, model selection, routing, text selection and YouTube alias changes. Its modified manifest, resource table, web pages, icons and classes6.dex are covered by the change notice in the APK.

The Android application ID is tech.agnisystems.anddive. Provider authorities, app-specific permissions, diagnostics and the notification self-filter use the new identity. Existing automation action names are preserved.

## Source migration for the icon build

Ported local model and GPU management, task and accessibility controls,
YouTube handling, messaging workflows, output copying and UI feedback into
the Android source tree. Updated Kotlin and LiteRT-LM dependencies and added
regression tests. The [migration guide](docs/anddive-runtime.md) records
the reference artifact and device validation checklist.
