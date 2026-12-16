#!/usr/bin/env bash
set -euo pipefail

test_root="$(cd -- "$(dirname -- "${BASH_SOURCE[0]}")" && pwd)"
project_root="$(cd -- "$test_root/../.." && pwd)"
test_out="$(mktemp -d "${TMPDIR:-/tmp}/modify-undo-verifier.XXXXXX")"
trap 'rm -rf -- "$test_out"' EXIT

# Explicit inputs keep this test's fake Android classes entirely outside app builds.
sources=(
  "$test_root/src/android/os/Looper.java"
  "$test_root/src/android/content/Context.java"
  "$test_root/src/android/content/pm/ApplicationInfo.java"
  "$test_root/src/android/content/pm/PackageInfo.java"
  "$test_root/src/android/content/pm/PermissionInfo.java"
  "$test_root/src/android/content/pm/PackageManager.java"
  "$test_root/src/com/often591/modify/Guard.java"
  "$test_root/src/com/often591/modify/ChangeLog.java"
  "$test_root/src/com/often591/modify/Shell.java"
  "$test_root/src/com/often591/modify/UndoVerifierHarness.java"
  "$project_root/app/src/main/java/com/often591/modify/TuningValues.java"
  "$project_root/app/src/main/java/com/often591/modify/FilePolicy.java"
  "$project_root/app/src/main/java/com/often591/modify/UndoPolicy.java"
  "$project_root/app/src/main/java/com/often591/modify/BoundedCommandOutput.java"
  "$project_root/app/src/main/java/com/often591/modify/AppCommandPolicy.java"
  "$project_root/app/src/main/java/com/often591/modify/AppOpPolicy.java"
  "$project_root/app/src/main/java/com/often591/modify/BackgroundPolicy.java"
  "$project_root/app/src/main/java/com/often591/modify/UndoVerifier.java"
)

if command -v javac >/dev/null 2>&1; then
  javac -encoding UTF-8 -d "$test_out" "${sources[@]}"
else
  java com.sun.tools.javac.Main -encoding UTF-8 -d "$test_out" "${sources[@]}"
fi
java -Xmx64m -cp "$test_out" com.often591.modify.UndoVerifierHarness

