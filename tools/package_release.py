"""Name distribution files using the APK's build metadata, never an independently typed version."""
import hashlib
import json
from pathlib import Path
import re
import shutil

source = Path("app/build/outputs/apk/release")
meta = json.loads((source / "output-metadata.json").read_text())
assert meta["applicationId"] == "com.often591.modify", "Package name changed"
assert len(meta["elements"]) == 1, "Expected one universal APK"
element = meta["elements"][0]
version = element["versionName"]
code = element["versionCode"]
assert re.fullmatch(r"[0-9]+(?:\.[0-9]+){1,2}", version), "Invalid release version"
assert isinstance(code, int) and code > 4, "versionCode must advance beyond v0.4"
apk = source / element["outputFile"]
assert apk.resolve().parent == source.resolve() and apk.is_file(), "Invalid APK output path"
if not Path(f"docs/RELEASE-v{version}.md").is_file():
    raise ValueError("Missing versioned release notes before signing handoff")
target = Path("ci-apks")
target.mkdir(exist_ok=True)
filename = f"Modify-v{version}.apk"
shutil.copyfile(apk, target / filename)
shutil.copyfile("app/build/outputs/apk/androidTest/debug/app-debug-androidTest.apk", target / "Modify-tests.apk")
shutil.copyfile("app/build/outputs/apk/probe/app-probe.apk", target / "Permission-probe.apk")
digest = hashlib.sha256(apk.read_bytes()).hexdigest()
(target / "SHA256SUMS.txt").write_text(f"{digest}  {filename}\n")
(target / "release-info.json").write_text(json.dumps({"version": version, "versionCode": code, "file": filename, "sha256": digest}))
print(f"Packaged {filename}, versionCode={code}, sha256={digest}")
