"""Install the Motorlog2 route storage and printable trip pages."""
import argparse
from pathlib import Path
import subprocess

parser = argparse.ArgumentParser(description=__doc__)
parser.add_argument("site", type=Path)
parser.add_argument("--php", default="php")
parser.add_argument("--check", action="store_true")
args = parser.parse_args()
site = args.site.absolute()

def replace(text, old, new):
    if text.count(old) != 1:
        raise SystemExit(f"Unexpected Motorlog2 source near {old!r}. No site files replaced.")
    return text.replace(old, new, 1)

routes = (Path(__file__).parent / "motorlog_trip_routes.php").read_text(encoding="utf-8")
target = site / "lib/trip_routes.php"
upgrading = target.exists()
changes = {}
if upgrading:
    p = site / "lib/services.php"
    existing = p.read_text(encoding="utf-8")
    if "'trip_metrics'=>true," in existing:
        raise SystemExit("Trip metrics already installed.")
    changes[p] = replace(existing, "'trip_routes'=>true,", "'trip_routes'=>true,'trip_metrics'=>true,")
    changes[target] = routes
else:
    p = site / "index.php"
    s = p.read_text(encoding="utf-8")
    s = replace(s, "require_once __DIR__.'/lib/fleet.php';", "require_once __DIR__.'/lib/fleet.php';\nrequire_once __DIR__.'/lib/trip_routes.php';")
    changes[p] = replace(s, "        case 'trip-csv':", "        case 'trip-view': print_trip_route($db,id_field($_GET['id'] ?? null,'Trip'));\n        case 'trip-csv':")
    p = site / "lib/fleet.php"
    s = p.read_text(encoding="utf-8")
    prefix, rest = s.split("function write_trip(", 1)
    trip, suffix = rest.split("function write_expense(", 1)
    trip = replace(trip, "if ($action === 'delete') { statement", "if ($action === 'delete') { trip_route_storage($db,$id,[]); statement")
    trip = replace(trip, "    if ($id) update_row", "    $route = array_key_exists('route_points',$d) ? validated_trip_route($d['route_points']) : null;\n    if ($id) update_row")
    trip = replace(trip, "    if ($previous &&", "    if ($route !== null) trip_route_storage($db,$id,$route);\n    if ($previous &&")
    changes[p] = prefix + "function write_trip(" + trip + "function write_expense(" + suffix
    p = site / "lib/services.php"
    changes[p] = replace(p.read_text(encoding="utf-8"), "return [...fleet_state($db),", "return [...fleet_state($db), 'trip_routes'=>true,'trip_metrics'=>true,")
    p = site / "assets/records.js"
    changes[p] = replace(p.read_text(encoding="utf-8"), "editDelete('trip',r.id))).join", "link('View / print',url('trip-view',{id:r.id}),{small:true})+editDelete('trip',r.id))).join")

if not args.check:
    backup = site.parent / (site.name + ("-route-metrics-backup" if upgrading else "-routes-backup"))
    if backup.exists():
        raise SystemExit(f"Backup already exists at {backup}. No site files replaced.")
    if not upgrading:
        # Provision the auxiliary table outside API write transactions on both PDO drivers.
        migration = """require 'lib/core.php'; $db=checked_db();
        $db->exec('CREATE TABLE IF NOT EXISTS trip_routes (trip_id INTEGER NOT NULL PRIMARY KEY, points LONGTEXT NOT NULL)');"""
        subprocess.run([args.php, "-r", migration], cwd=site, check=True)
    backup.mkdir(exist_ok=False)
    for p in changes:
        original = backup / p.relative_to(site)
        original.parent.mkdir(parents=True, exist_ok=True)
        original.write_bytes(p.read_bytes())
    if not upgrading:
        target.write_text(routes, encoding="utf-8")
    for p, content in changes.items():
        p.write_text(content, encoding="utf-8")
    print(f"Original website files backed up to {backup}.")
print("Motorlog2 trip route integration checked.")
