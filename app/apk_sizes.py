"""Measure APK entry sizes on disk and expanded. No credentials or file contents."""
import collections
import os
import sys
import zipfile

for path in sys.argv[1:]:
    groups = collections.defaultdict(collections.Counter)
    with zipfile.ZipFile(path) as apk:
        for entry in apk.infolist():
            name = entry.filename
            group = "/".join(name.split("/")[:2]) if name.startswith("lib/") else (
                "dex" if name.endswith(".dex") else name.split("/")[0])
            groups[group].update(packed=entry.compress_size, raw=entry.file_size)
        print("ORSize", path, os.stat(path).st_size)
        for key, counts in groups.items():
            if counts["raw"] > 100000:
                print("ORGroup", key, counts["packed"], counts["raw"])
        for entry in sorted(apk.infolist(), key=lambda x: -x.compress_size)[:6]:
            print("ORLargest", entry.filename, entry.compress_size)
