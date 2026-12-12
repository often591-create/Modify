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
PINNED={'rabbit320.mp4': 'd0502ba7824940e90424847cd6094c858bab778703e382a0fbb71db533e4ad30', 'rabbit320.webm': '074b046f0832c1c262a7a3e015b042092fa226b1550b83a7d14cca9025d34e1e', 'viper.mp3': '600e0c5dd0f62a078cd42c854f0d18b66bc0ca48c63b952b88f4c9d6c8971d38', 'viper.ogg': '02c3fffefe8537f37f8002d0eff2ed3c49a98876a2f180ac432152674ccbb4ab'}
# Real audio/video samples (MDN learning-area). Pinned by SHA-256 so upstream edits fail CI loudly.
media="https://raw.githubusercontent.com/mdn/learning-area/main/html/multimedia-and-embedding/video-and-audio-content/"
for name,digest in tuple((n,None) for n in PINNED):
    with urllib.request.urlopen(media+name,timeout=60) as r:
        data=r.read(20*1024*1024+1)
    if not data or len(data)>20*1024*1024:
        raise ValueError(name)
    expected=PINNED[name]
    actual=hashlib.sha256(data).hexdigest()
    if actual!=expected:
        raise ValueError(name+" changed upstream: "+actual)
    (root/name).write_bytes(data)
    print(name,len(data),actual)
