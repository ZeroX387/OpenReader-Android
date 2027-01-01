"""Verify both the resolved graph and what was actually packaged."""
import sys
import zipfile
from pathlib import Path

apk, graph, edition = sys.argv[1:]
assert edition in ("phone", "eink", "store")
phone = edition == "phone"
deps = Path(graph).read_text()
assert ("com.google.mlkit:translate:" in deps) == phone
assert ("com.google.mlkit:text-recognition:" in deps) == (edition != "store")
if edition == "store":
    assert "mlkit" not in deps.lower()
with zipfile.ZipFile(apk) as z:
    names = z.namelist()
    import hashlib
    for name, expected in {'assets/pdfbox/LICENSE.txt': '8ceed6051cbd7f6d5d56bad8ca5e73f0414fb13cbe0c4170f7c4c9beaa1a7679', 'assets/pdfbox/NOTICE.txt': '8191c60848b9e5666a1ee50a65a7f6eab7339dc1ea20b52092f3eac5ef10d0cd'}.items():
        assert hashlib.sha256(z.read(name)).hexdigest() == expected, name
    manual = [z.read(n) for n in names if n.startswith("res/") and n.endswith(".txt")]
    assert any(b"Copyright (c) 2026 huangchengqian" in b and b"Liberation Sans Regular" in b for b in manual)
    for lang in ("ru", "en"):
        for kind in ("terms", "privacy"):
            body = z.read(f"assets/legal/{kind}_{lang}.txt").decode()
            if kind == "privacy": assert {"phone":"Phone", "store":"Store", "eink":"E-Ink"}[edition] + " — " in body
            assert kind != "privacy" or "90 " in body

    assert any(n.endswith("/libtesseract.so") for n in names)
    assert any(n.endswith("/libmlkit_google_ocr_pipeline.so") for n in names) == (edition != "store")
    if edition == "store":
        assert "assets/eng.traineddata" in names
        assert not any("mlkit" in n.lower() for n in names)
        assert not any(b"/mlkit/" in z.read(n) for n in names if n.endswith(".dex"))
    assert any(n.endswith("/libtranslate_jni.so") for n in names) == phone
    assert (b"com.google.mlkit:translate:" in z.read("assets/dependency_notices.txt")) == phone
    for marker in (b"Lcom/google/mlkit/nl/translate/", b"powered by Google Translate"):
        assert any(marker in z.read(n) for n in names if n.endswith(".dex")) == phone, marker
print("Verified distribution", edition)
