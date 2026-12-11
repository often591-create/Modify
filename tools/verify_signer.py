"""Extract the single certificate identity from apksigner output; fail closed."""
import re
import sys

def fingerprint(text):
    pattern = r"(?im)^[ \t]*(?:Signer[ \t]+#\d+|V[1-4](?:\.\d+)?[ \t]+Signer(?:[ \t]+#\d+)?):?[ \t]+certificate[ \t]+SHA-256[ \t]+digest[ \t]*:[ \t]*([a-f0-9:]+)[ \t]*\r?$"
    values = {x.replace(":", "").lower() for x in re.findall(pattern, text)}
    if len(values) != 1 or not all(re.fullmatch(r"[0-9a-f]{64}", x) for x in values):
        raise ValueError("Expected exactly one unique valid signer certificate")
    return values.pop()

if __name__ == "__main__":
    a, b = "a"*64, "b"*64
    assert fingerprint("Signer #1 certificate SHA-256 digest: "+a) == a
    assert fingerprint("V2 Signer: certificate SHA-256 digest: "+a) == a
    assert fingerprint("V2 Signer: certificate SHA-256 digest: "+a+"\nV3 Signer: certificate SHA-256 digest: "+a) == a
    for bad in ("", "V2 Signer: certificate SHA-256 digest: "+a+"\nV3 Signer: certificate SHA-256 digest: "+b):
        try:
            fingerprint(bad)
        except ValueError:
            continue
        raise AssertionError("Invalid signer output accepted")
    print(fingerprint(open(sys.argv[1], encoding="utf-8").read()))
