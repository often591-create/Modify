#!/usr/bin/env python3
"""Validates the bundled preinstalled-app reference list (assets/preinstalled/apps.json)."""
import json, re, sys, pathlib
root = pathlib.Path(__file__).resolve().parent.parent
doc = json.loads((root / "app/src/main/assets/preinstalled/apps.json").read_text(encoding="utf-8"))
guard = (root / "app/src/main/java/com/often591/modify/Guard.java").read_text(encoding="utf-8")
fixed = set(re.findall(r'"([A-Za-z0-9_.]+)"', guard[guard.index("FIXED"):guard.index("));")]))
errors, count = [], 0
package = re.compile(r"[A-Za-z0-9_]+(\.[A-Za-z0-9_]+)+")
if doc.get("schema") != 1: errors.append("schema must be 1")
if not re.fullmatch(r"\d{4}-\d{2}-\d{2}", doc.get("updated", "")): errors.append("updated date")
ids = set()
for brand in doc["brands"]:
    if brand["id"] in ids: errors.append("duplicate brand " + brand["id"])
    ids.add(brand["id"])
    if not brand["match"] or any(m != m.lower() for m in brand["match"]): errors.append("brand match must be lower case: " + brand["id"])
    seen = set()
    for app in brand["apps"]:
        count += 1
        p = app["package"]
        if not package.fullmatch(p) or len(p) > 255: errors.append("bad package " + p)
        if p in seen: errors.append("duplicate " + p)
        seen.add(p)
        if app["level"] not in ("safe", "caution"): errors.append("level " + p)
        if app["edition"] not in ("cn", "global", "both"): errors.append("edition " + p)
        if not app["name"].strip() or not app["purpose"].strip() or len(app["purpose"]) > 60: errors.append("text " + p)
        if app["level"] == "safe" and (p in fixed or p.startswith("com.android.providers.")):
            errors.append("protected component marked safe: " + p)
if errors:
    print("\n".join(errors)); sys.exit(1)
print("Preinstalled list: %d entries in %d brands validated" % (count, len(ids)))
