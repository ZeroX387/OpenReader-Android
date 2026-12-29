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
for language in ["ru", "de", "es", "fr", "zh", "ja"]:
    assert keys("-" + language) == base, language
print("Verified keys and format arguments", len(base), "x 7")
