"""Publish only an immutable, verified version. A repeated run for the same commit is harmless."""
import hashlib
import json
import os
from pathlib import Path
import re
import subprocess
from release_guard import verify_upload

folder = Path("ci-apks")
info = json.loads((folder / "release-info.json").read_text())
version = info["version"]
assert re.fullmatch(r"[0-9]+(?:\.[0-9]+){1,2}", version)
assert info["file"] == f"Modify-v{version}.apk"
assert hashlib.sha256((folder / info["file"]).read_bytes()).hexdigest() == info["sha256"]
tag = f"v{version}"
notes = Path("docs") / f"RELEASE-v{version}.md"
assert notes.is_file(), "Release notes for this version are required"
head = os.environ["GITHUB_SHA"]
existing = subprocess.run(["gh", "release", "view", tag, "--json", "tagName"], capture_output=True, text=True)
if existing.returncode == 0:
    ref = json.loads(subprocess.check_output(["gh", "api", f"repos/{os.environ['GITHUB_REPOSITORY']}/git/ref/tags/{tag}"], text=True))
    assert ref["object"]["type"] == "commit" and ref["object"]["sha"] == head, "Version already published from another commit; increment versionCode/versionName"
    verify_upload(tag, info, head, draft=False)
    print(f"{tag} is already published from this exact commit; preserving existing APK")
else:
    latest = subprocess.run(["gh", "release", "view", "--json", "tagName"], capture_output=True, text=True)
    if latest.returncode == 0:
        old_tag = json.loads(latest.stdout)["tagName"]
        result = subprocess.run(["gh", "api", f"repos/{os.environ['GITHUB_REPOSITORY']}/contents/app/build.gradle?ref={old_tag}", "--jq", ".content"], capture_output=True, text=True, check=True)
        import base64
        previous = base64.b64decode(result.stdout).decode()
        match = re.search(r"versionCode\s+(\d+)", previous)
        assert match and info["versionCode"] > int(match.group(1)), "versionCode did not increase"
    from release_handoff import make_handoff
    handoff = make_handoff(folder, info, head)
    subprocess.run(["gh", "release", "create", tag, "--draft", str(folder / info["file"]), str(handoff), str(folder / "SHA256SUMS.txt"),
                    "--target", head, "--title", f"Modify {tag}", "--notes-file", str(notes)], check=True)

    verify_upload(tag, info, head, draft=True)
    subprocess.run(["gh", "release", "edit", tag, "--draft=false", "--latest"], check=True)
    verify_upload(tag, info, head, draft=False)
