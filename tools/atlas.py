"""Build the offline atlas on CI from pinned, public-domain Natural Earth data."""
import json
import subprocess
from pathlib import Path

ROOT = "https://raw.githubusercontent.com/nvkelso/natural-earth-vector/ca96624a56bd078437bca8184e78163e5039ad19/geojson"
OUT = Path("app/src/main/assets")
OUT.mkdir(exist_ok=True, parents=True)


def features(name):
    raw = subprocess.check_output(["curl", "-fsSL", "--retry", "3", "--max-time", "120",
                                   f"{ROOT}/ne_{name}.geojson"])
    return json.loads(raw)["features"]


# Store only coastlines, without political borders.
with (OUT / "land.txt").open("w") as out:
    for feature in features("50m_land"):
        g = feature["geometry"]
        polygons = [g["coordinates"]] if g["type"] == "Polygon" else g["coordinates"]
        for polygon in polygons:
            ring = polygon[0]
            out.write(" ".join(f"{v:.3f}" for xy in ring for v in xy[:2]) + "\n")

# Prefer the larger settlement where multiple names coincide.
cities = sorted(features("10m_populated_places"), key=lambda f: f["properties"]["POP_MAX"] or 0, reverse=True)
with (OUT / "places.txt").open("w", encoding="utf8") as out:
    for feature in cities:
        p = feature["properties"]
        lon, lat = feature["geometry"]["coordinates"][:2]
        names = [p.get(k) for k in ("NAME_ZH", "NAME_ZHT", "NAME_EN", "NAME", "NAMEASCII")]
        aliases = sorted({" ".join(x.split()) for x in names if x})
        out.write("\t".join([f"{lon:.4f}", f"{lat:.4f}"] + aliases) + "\n")
assert len(cities) > 5000 and (OUT / "land.txt").stat().st_size > 100000
