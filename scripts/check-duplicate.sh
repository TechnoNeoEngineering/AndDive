#!/usr/bin/env bash
# Run after :app:testDebugUnitTest. Uses the same pinned Kotlin and SDK as the app.
set -euo pipefail
cache="${GRADLE_USER_HOME:-$HOME/.gradle}/caches/modules-2/files-2.1"
stdlib=("$cache"/org.jetbrains.kotlin/kotlin-stdlib/2.4.0/*/kotlin-stdlib-2.4.0.jar)
classes=app/build/intermediates/runtime_app_classes_jar/debug/bundleDebugClassesToRuntimeJar/classes.jar
classpath="$classes:${stdlib[0]}:${ANDROID_HOME:?Set ANDROID_HOME}/platforms/android-36.1/android.jar"
tmp="$(mktemp -d)"
trap 'rm -f "$tmp/dive/CheckDuplicate.class" "$tmp/dive/CheckDuplicate\$Counter.class"; rmdir "$tmp/dive" "$tmp"' EXIT
javac -proc:none -classpath "$classpath" -d "$tmp" scripts/CheckDuplicate.java
java -classpath "$tmp:$classpath" dive.CheckDuplicate
