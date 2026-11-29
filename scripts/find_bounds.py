"""Print the tap point (x y) of the first on-screen element whose text/description matches.
Usage: find_bounds.py ui.xml "Text" [contains]"""
import re, sys, xml.etree.ElementTree as ET

path, target = sys.argv[1], sys.argv[2]
contains = len(sys.argv) > 3
try:
    root = ET.parse(path).getroot()
except Exception:
    sys.exit(0)
nodes = list(root.iter("node"))
def label(n): return (n.get("text") or "") or (n.get("content-desc") or "")
def match(n):
    if target.startswith("id:"):
        return (n.get("resource-id") or "").endswith("/" + target[3:])
    if target.startswith("class:"):
        return (n.get("class") or "") == target[6:]
    t = label(n).strip()
    return t.lower() == target.lower() or (contains and target.lower() in t.lower())
for n in nodes:
    if match(n):
        m = re.findall(r"\d+", n.get("bounds", ""))
        if len(m) == 4:
            x1, y1, x2, y2 = map(int, m)
            if x2 > x1 and y2 > y1:
                print((x1 + x2) // 2, (y1 + y2) // 2)
                break
