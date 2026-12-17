"""Attach the exact tracked source and verified release APK to a single release."""
from hashlib import sha256
from pathlib import Path
import subprocess
import zipfile


def make_handoff(folder, info, head):
    if subprocess.check_output(["git", "rev-parse", "HEAD"], text=True).strip() != head:
        raise ValueError("Unexpected checkout")
    version = info["version"]
    apk = folder / info["file"]
    if sha256(apk.read_bytes()).hexdigest() != info["sha256"]:
        raise ValueError("APK digest mismatch")
    dest = folder / f"Modify-Handoff-v{version}.zip"
    subprocess.run(["git", "archive", "--format=zip", "--prefix=Modify/", "-o", str(dest), head], check=True)
    with zipfile.ZipFile(dest, "a", compression=zipfile.ZIP_DEFLATED) as z:
        z.write(apk, apk.name, compress_type=zipfile.ZIP_STORED)
        z.write(folder / "release-info.json", "release-info.json")
        z.writestr("COMMIT.txt", head + "\n")
        z.writestr("START-HERE.md", z.read("Modify/docs/HANDOFF.md"))
        sums = "".join(f"{sha256(z.read(p)).hexdigest()}  {p}\n" for p in z.namelist() if not p.endswith("/"))
        z.writestr("SHA256SUMS.txt", sums)
    with zipfile.ZipFile(dest) as z:
        if z.testzip() or sha256(z.read(apk.name)).hexdigest() != info["sha256"]:
            raise ValueError("Handoff verification failed")
    (folder / "SHA256SUMS.txt").write_text(
        f"{info['sha256']}  {apk.name}\n{sha256(dest.read_bytes()).hexdigest()}  {dest.name}\n")
    return dest
