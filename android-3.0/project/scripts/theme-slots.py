"""Builds the Android color slot catalogue, including names used by older theme packs."""
import json, os, re, sys

ROOT = os.path.join(os.path.dirname(os.path.abspath(__file__)), "..", "app-android", "app", "src", "main")
CALL = re.compile(r'themeColor\("([^"]+)",\s*(0x[0-9A-Fa-f]{8})')

slots = {}
for dp, _, fs in os.walk(os.path.join(ROOT, "java")):
    for f in fs:
        if not f.endswith(".kt"):
            continue
        for name, value in CALL.findall(open(os.path.join(dp, f), encoding="utf-8").read()):
            value = "0x" + value[2:].upper()
            if slots.setdefault(name, value) != value:
                sys.exit(f"{name}: two defaults, {slots[name]} and {value}")

with open(os.path.join(ROOT, "..", "..", "theme", "retired-color-slots.json"), encoding="utf-8") as fh:
    retired = json.load(fh)
for name, value in retired.items():
    if name in slots:
        sys.exit(f"{name}: used by the app and listed as retired")
    slots[name] = value

out = os.path.join(ROOT, "assets", "theme", "color-slots.json")
os.makedirs(os.path.dirname(out), exist_ok=True)
with open(out, "w", encoding="utf-8", newline="\n") as fh:
    json.dump(dict(sorted(slots.items())), fh, indent=1)
    fh.write("\n")
print(len(slots), "slots")
