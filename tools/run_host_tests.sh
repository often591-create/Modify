#!/usr/bin/env bash
set -euo pipefail
classes="$(mktemp -d)"
trap 'rm -rf "$classes"' EXIT
sources=("app/src/main/java/com/often591/modify/wifi/core/Downloader.java")
for name in ObbDigest NetworkTraffic VerifiedOutput ReviewedApk SystemUndoPolicy BackgroundPolicy AppMemoryTimeline AppTargetPolicy AppMemoryPolicy AppOpPolicy SpecialPolicy AccessPolicy FileIntegrity PcmMix TextConvert ConvertPolicy FileDetector AppCommandPolicy AppPermissionPolicy ApkFacts ApkManifest ArchivePolicy ArchiveFormat ArchivePreflight Rar5Integrity ArchiveDecoder ArchiveReader BoundedCommandOutput BundleToc CapturePolicy ConnectionWorker DisplayWatchdog FilePolicy InstallCheck InstallResult InstallSessionPolicy MonitorData MonitorLoop BluetoothAudioPolicy OfficeText AdbHostPolicy AdbTransport AdbKey AdbClient AdbSocketTransport BluetoothCodecInfo BluetoothReadWorker FeedbackPolicy PhotoGradePolicy BugReportPolicy BugReportFiles BugReportZipInput TuningValues UndoPolicy ApkSharePath ZipSafety ZipNames ReportBundle ReportEvidence; do
  sources+=("app/src/main/java/com/often591/modify/$name.java")
done
java com.sun.tools.javac.Main -encoding UTF-8 -d "$classes" "${sources[@]}" tools/*Test.java
for test in ObbDigestTest DownloaderCancellationRaceTest NetworkTrafficTest VerifiedOutputTest ReviewedApkTest SystemUndoPolicyTest BackgroundPolicyTest AppMemoryTimelineTest AppTargetPolicyTest AppMemoryPolicyTest AppOpPolicyTest AccessPolicyTest FileIntegrityTest TextConvertTest ConvertPolicyTest FileDetectorTest InstallerResultTest AppCommandPolicyTest AppPermissionPolicyTest ConnectionWorkerTest MonitorLoopTest BluetoothAudioPolicyTest AdbClientTest AdbHostPolicyTest OfficeTextTest BluetoothCodecInfoTest BluetoothReadWorkerTest FeedbackPolicyTest PhotoGradePolicyTest BugReportPolicyTest BugReportFilesTest BugReportZipInputTest BoundedCommandOutputTest TuningValuesTest DisplayWatchdogTest FileMonitorTest CapturePolicyTest BundleTocTest ArchiveSecurityTest ArchiveFormatTest ArchivePreflightTest Rar5IntegrityTest ApkSharePathTest ZipSafetyTest UndoPolicyTest RecyclePolicyTest PcmMixTest ReportBundleNestedTest; do
  java -Xmx64m -cp "$classes" "com.often591.modify.$test"
done
java -Xmx64m -cp "$classes" com.often591.modify.InstallCheckTest
java -Xmx128m -cp "$classes" com.often591.modify.ApkFactsTest "${1:-app/build/outputs/apk/debug/app-debug.apk}"
java -Xmx128m -cp "$classes" com.often591.modify.ArchiveInstallTest "${1:-app/build/outputs/apk/debug/app-debug.apk}"
python3 tools/check_preinstalled.py
python3 tools/native_rename_test.py
bash tools/undo_verifier_tests/run.sh

