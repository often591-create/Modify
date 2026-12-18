"""Check Chinese translations for missing entries, array lengths and format arguments."""
from pathlib import Path
import re
from xml.etree import ElementTree as ET

def entries(folder):
    result = {}
    for path in sorted(folder.glob("*.xml")):
        for node in ET.parse(path).getroot():
            if node.tag not in ("string", "string-array", "plurals"):
                continue
            key = node.tag, node.attrib["name"]
            if key in result:
                raise ValueError(f"Duplicate {key} in {folder}")
            rows = [node] if node.tag == "string" else list(node)
            result[key] = [sorted(re.findall(r"%(?:\d+\$)?(?:\.\d+)?[dsf]", "".join(row.itertext()))) for row in rows]
    return result

if __name__ == "__main__":
    res = Path(__file__).resolve().parents[1] / "app/src/main/res"
    variants = ["zh-rTW", "zh-rCN", "b+zh+Hans", "b+zh+Hant"]
    packs = [entries(res / ("values-" + lang)) for lang in variants]
    keys = set().union(*packs)
    errors = [key for key in sorted(keys) if any(p.get(key) != packs[0].get(key) for p in packs)]
    if errors:
        raise SystemExit(f"Chinese translation mismatch: {errors}")
    print(f"{len(keys)} resources in each of {len(packs)} Chinese variants")
