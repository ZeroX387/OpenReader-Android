"""Verify both the resolved graph and what was actually packaged."""
import sys
import zipfile
from pathlib import Path

apk, graph, edition = sys.argv[1:]
assert edition in ("phone", "eink")
phone = edition == "phone"
deps = Path(graph).read_text()
assert ("com.google.mlkit:translate:" in deps) == phone
assert "com.google.mlkit:text-recognition:" in deps
with zipfile.ZipFile(apk) as z:
    names = z.namelist()
    assert any(n.endswith("/libtesseract.so") for n in names)
    assert any(n.endswith("/libmlkit_google_ocr_pipeline.so") for n in names)
    assert any(n.endswith("/libtranslate_jni.so") for n in names) == phone
    assert (b"com.google.mlkit:translate:" in z.read("assets/dependency_notices.txt")) == phone
    for marker in (b"Lcom/google/mlkit/nl/translate/", b"powered by Google Translate"):
        assert any(marker in z.read(n) for n in names if n.endswith(".dex")) == phone, marker
print("Verified distribution", edition)
