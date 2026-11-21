"""Install the Android inspection checklist into an existing Motorlog2 site."""
import argparse
import hashlib
import re
from pathlib import Path

parser = argparse.ArgumentParser(description=__doc__)
parser.add_argument("site", type=Path)
parser.add_argument("--check", action="store_true")
args = parser.parse_args()

source = Path(__file__).resolve().parents[1] / "app/src/main/java/com/example/vehicletriplogger/MainActivity.kt"
source = source.read_text(encoding="utf-8").split("fun defaultInspection()", 1)[1].split("return groups.flatMap", 1)[0]
groups = re.findall(r'"([^"\n]+)" to listOf\((.*?)\)', source, re.S)
entries = [(group, title) for group, body in groups for title in re.findall(r'"([^"\n]+)"', body)]
if not entries or len({title for _, title in entries}) != len(entries):
    raise SystemExit("Could not extract unique Android checklist questions.")

def php_string(text):
    return "'" + text.replace("\\", "\\\\").replace("'", "\\'") + "'"

def change(text, old, new, count=1):
    if text.count(old) != count:
        raise SystemExit(f"Unexpected Motorlog2 source near {old!r}. No files written.")
    return text.replace(old, new)

mobile = "const MOBILE_CHECKLIST = [\n" + "".join(
    f"    'mobile_{hashlib.sha256(title.encode()).hexdigest()[:24]}'=>[{php_string(group)},{php_string(title)}],\n"
    for group, title in entries
) + "];\n"
updates = {}
for relative in ("lib/documents.php", "lib/printing.php", "lib/services.php", "assets/workflows.js"):
    path = args.site / relative
    updates[path] = path.read_text(encoding="utf-8")

docs, printing, services, js = updates.values()
if "const MOBILE_CHECKLIST" in docs:
    raise SystemExit("The shared checklist is already installed.")
selector = """
function inspection_checklist(array $items): array {
    return array_intersect_key($items, CHECKLIST) ? CHECKLIST : MOBILE_CHECKLIST;
}
"""
docs = change(docs, "const RESULTS =", mobile + selector + "\nconst RESULTS =")
docs = change(docs, 'foreach (CHECKLIST as $key=>[$group,$label])', "foreach (inspection_checklist($old ? (json_array($old['payload'])['items'] ?? []) : []) as $key=>[$group,$label])")
docs = change(docs, '!isset(CHECKLIST[$key])', "!isset(inspection_checklist(json_array($doc['payload'])['items'] ?? [])[$key])")
printing = change(printing, 'foreach (CHECKLIST as', "foreach (inspection_checklist($p['items'] ?? []) as", 2)
printing = printing.replace("CHECKLIST[", "(MOBILE_CHECKLIST + CHECKLIST)[")
services = change(services, "'checklist'=>CHECKLIST", "'checklist'=>MOBILE_CHECKLIST,'legacy_checklist'=>CHECKLIST")
js = change(js, "function inspectionEditor(d,photos){", """function checklistFor(items){
 const legacy=cfg().legacy_checklist||{};
 return Object.keys(items||{}).some(key=>Object.hasOwn(legacy,key))?legacy:cfg().checklist;
}
function inspectionEditor(d,photos){
 const checklist=checklistFor(d.items);""")
js = change(js, "Object.entries(cfg().checklist)){", "Object.entries(checklist)){")
js = change(js, 'aria-valuemax="${Object.keys(cfg().checklist).length}"', 'aria-valuemax="${Object.keys(checklist).length}"')
js = change(js, "Object.keys(cfg().checklist).map(key=>", "[...form.querySelectorAll('[data-check-item]')].map(row=>row.dataset.checkItem).map(key=>")
js = change(js, "Object.entries(cfg().checklist).map", "Object.entries(checklistFor(data.items)).map", 2)
start = js.index("function docDetails(doc)")
js = js[:start] + js[start:].replace("checklistFor(data.items)", "checklistFor(d.items)")
js = change(js, "Object.keys(cfg().checklist).length", "form.querySelectorAll('[data-check-item]').length")
js = js.replace("cfg().checklist[i.item_key]?.[1]", "checklistFor(d.items)[i.item_key]?.[1]")
js = js.replace("cfg().checklist[issue.item_key]?.[1]", "(cfg().checklist[issue.item_key]||cfg().legacy_checklist?.[issue.item_key])?.[1]")

if not args.check:
    backup = args.site.parent / (args.site.name + "-inspection-backup")
    backup.mkdir(exist_ok=False)
    for path, content in zip(updates, (docs, printing, services, js), strict=True):
        copy = backup / path.relative_to(args.site)
        copy.parent.mkdir(parents=True, exist_ok=True)
        copy.write_bytes(path.read_bytes())
        path.write_text(content, encoding="utf-8")
    print(f"Original files backed up to {backup}.")
print(f"{len(entries)} Android inspection questions validated.")
