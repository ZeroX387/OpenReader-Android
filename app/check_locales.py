import re
import xml.etree.ElementTree as ET
from pathlib import Path

root = Path(__file__).parent / "src/main/res"
def keys(locale):
    entries = ET.parse(root / ("values" + locale) / "strings.xml")
    result = {}
    for item in entries.findall("string"):
        name = item.attrib["name"]
        assert name not in result and item.text.strip(), name
        result[name] = sorted(re.findall(r"%\d+\$[ds]", item.text))
    assert entries.find("plurals/item[@quantity='other']") is not None
    return result

base = keys("")
assert not re.search("[а-яА-ЯёЁ]", (root / "values/strings.xml").read_text())
for language in ["ru", "de", "es", "fr", "zh", "ja"]:
    assert keys("-" + language) == base, language
    if language != "ru":
        assert not re.search("[а-яА-ЯёЁ]", (root / ("values-" + language) / "strings.xml").read_text()), language
print("Verified keys and format arguments", len(base), "x 7")

sources = [p for edition in ("main", "phone", "eink") for p in (root.parents[1] / edition / "java").rglob("*.kt")]
used = set(re.findall(r"R\.string\.(\w+)", "\n".join(p.read_text() for p in sources)))
assert used == set(base), ("unused", set(base) - used, "missing", used - set(base))
for language, quantities in {"ru": {"one","few","many","other"}, "es": {"one","many","other"},
                              "fr": {"one","many","other"}, "de": {"one","other"}, "": {"one","other"},
                              "ja": {"other"}, "zh": {"other"}}.items():
    xml = ET.parse(root / ("values-" + language if language else "values") / "strings.xml")
    variants = xml.findall("plurals[@name='books_count']/item")
    assert {x.attrib["quantity"] for x in variants} == quantities
    assert all("%d" in x.text for x in variants)
# Review inventory only: include parser diagnostics, compatibility keys, examples and legal text.
for path in sources:
    for line_no, line in enumerate(path.read_text().splitlines(), 1):
        if re.search(r'"[^"]*[а-яА-ЯёЁ]|(?:Text|label|t)\("[A-Za-z]', line):
            print("literal", path.name, line_no, line.strip()[:96])
