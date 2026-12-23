import hashlib
import json
import re
import zipfile
from pathlib import Path

root = Path(__file__).parent
lang = root / "src/main/resources/lang"
out = root / "build/xiyuslogin-lang.zip"
out.parent.mkdir(exist_ok=True)
slots = re.compile(r"\{(\w+)}")
base = json.loads((lang / "en_us.json").read_text(encoding="utf8"))

with zipfile.ZipFile(out, "w") as pack:
    def add(name, data):
        pack.writestr(zipfile.ZipInfo(name), json.dumps(data, ensure_ascii=False, indent=2))

    add("pack.mcmeta", {"pack": {"description": "XiyusLogin", "pack_format": 34,
        "supported_formats": [34, 999], "min_format": 34, "max_format": 999}})
    for file in sorted(lang.glob("*.json")):
        messages = json.loads(file.read_text(encoding="utf8"))
        assert messages.keys() == base.keys()
        translations = {}
        for key, value in messages.items():
            order = slots.findall(base[key])
            assert sorted(order) == sorted(slots.findall(value)), key
            translations["xiyuslogin." + key.lower()] = slots.sub(
                lambda m: f"%{order.index(m[1])+1}$s", value.replace("&", "§").replace("%", "%%"))
        add(f"assets/xiyuslogin/lang/{file.name}", translations)
print(hashlib.sha1(out.read_bytes()).hexdigest())
