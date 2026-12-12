"""Download pinned CC0 samples into test APK assets only."""
import hashlib, pathlib, sys, urllib.request
root=pathlib.Path(sys.argv[1]) / "public-samples"
root.mkdir(parents=True, exist_ok=True)
base="https://raw.githubusercontent.com/domdomegg/sample-files/d2baa46a5927e00df94f95c6785cefd37d44b360/"
for name in ("sample.jpg","sample.png","sample1_small.pdf","sample.csv","sample.json","sample.txt","sample.zip","sample.docx","sample.xlsx","sample.pptx"):
    with urllib.request.urlopen(base+name,timeout=30) as r:
        data=r.read(20*1024*1024+1)
    if not data or len(data)>20*1024*1024:
        raise ValueError(name)
    (root/name).write_bytes(data)
    print(name,len(data),hashlib.sha256(data).hexdigest())
