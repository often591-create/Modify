"""Check all three uploaded release files before making a draft public."""
from hashlib import sha256
import json
from pathlib import Path
import subprocess
from tempfile import TemporaryDirectory
from zipfile import ZipFile


def verify_files(folder, info, head):
    apk = folder / info["file"]
    archive = folder / ("Modify-Handoff-v" + info["version"] + ".zip")
    sums = folder / "SHA256SUMS.txt"
    expected = [info["sha256"] + "  " + apk.name,
                sha256(archive.read_bytes()).hexdigest() + "  " + archive.name]
    if sums.read_text(encoding="utf-8").splitlines() != expected:
        raise ValueError("Checksum attachment does not match both artifacts")
    if sha256(apk.read_bytes()).hexdigest() != info["sha256"]:
        raise ValueError("Downloaded APK differs from the signed CI input")
    with ZipFile(archive) as z:
        if z.testzip() or z.read("COMMIT.txt").decode().strip() != head:
            raise ValueError("Invalid handoff archive or checkout")
        if sha256(z.read(apk.name)).hexdigest() != info["sha256"]:
            raise ValueError("APK inside handoff differs from CI input")


def verify_upload(tag, info, head, draft):
    meta = json.loads(subprocess.check_output(
        ["gh", "release", "view", tag, "--json", "isDraft,isPrerelease,targetCommitish,assets,tagName"]))
    if meta["tagName"] != tag or meta["isDraft"] != draft or meta["isPrerelease"]:
        raise ValueError("Unexpected release state")
    if draft and meta["targetCommitish"] != head:
        raise ValueError("Unexpected draft target")
    names = {info["file"], f"Modify-Handoff-{tag}.zip", "SHA256SUMS.txt"}
    if not names.issubset({a["name"] for a in meta["assets"]}):
        raise ValueError("Incomplete release")
    with TemporaryDirectory() as tmp:
        args = ["gh", "release", "download", tag, "--dir", tmp]
        for name in sorted(names):
            args.extend(["--pattern", name])
        subprocess.run(args, check=True)
        verify_files(Path(tmp), info, head)
