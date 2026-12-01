#!/usr/bin/env python3
"""
Builds app/src/main/assets/foods.dat (gzipped TSV; not named .gz, which Android packaging mangles) from USDA FoodData Central (public domain, CC0):

  * FNDDS survey foods: about 5,400 foods "as eaten" (a chicken burrito, a latte, pizza from a
    restaurant) with household portions ("1 burrito", "1 cup").
  * SR Legacy: about 7,800 ingredient-level foods with household portions ("1 cup, chopped").

One line per food, tab-separated:

  fdc_id  source(S=survey, R=SR Legacy)  description  category  nutrients  portions

nutrients: comma-separated values per 100 g in the order of NUTRIENTS below (blank = not reported)
portions:  label~grams joined by |

Run by .github/workflows/food-data.yml, which commits the result. Also writes
scripts/foods-report.txt with counts and samples.
"""
import csv
import gzip
import io
import os
import sys
import urllib.request
import zipfile
from collections import defaultdict

SOURCES = [
    ("S", "survey_fndds_food", "https://fdc.nal.usda.gov/fdc-datasets/FoodData_Central_survey_food_csv_2024-10-31.zip"),
    ("R", "sr_legacy_food", "https://fdc.nal.usda.gov/fdc-datasets/FoodData_Central_sr_legacy_food_csv_2018-04.zip"),
]

# (key, FDC nutrient ids in order of preference, expected unit). Order is the asset's column order;
# app/src/main/java/.../data/Nutrients.kt must list the same keys in the same order.
NUTRIENTS = [
    ("kcal", [1008], "KCAL"),
    ("pro", [1003], "G"),
    ("carb", [1005], "G"),
    ("fat", [1004], "G"),
    ("fib", [1079], "G"),
    ("sug", [2000, 1063], "G"),
    ("sat", [1258], "G"),
    ("chol", [1253], "MG"),
    ("na", [1093], "MG"),
    ("k", [1092], "MG"),
    ("ca", [1087], "MG"),
    ("fe", [1089], "MG"),
    ("mg", [1090], "MG"),
    ("zn", [1095], "MG"),
    ("vA", [1106], "UG"),
    ("vC", [1162], "MG"),
    ("vD", [1114], "UG"),
    ("vE", [1109], "MG"),
    ("vK", [1185], "UG"),
    ("b6", [1175], "MG"),
    ("b12", [1178], "UG"),
    ("fol", [1190], "UG"),
]

ROOT = os.path.dirname(os.path.dirname(os.path.abspath(__file__)))
OUT = os.path.join(ROOT, "app", "src", "main", "assets", "foods.dat")
REPORT = os.path.join(ROOT, "scripts", "foods-report.txt")
csv.field_size_limit(sys.maxsize)


def fetch(url):
    print("downloading", url, flush=True)
    req = urllib.request.Request(url, headers={"User-Agent": "daily-facts-build/1.0"})
    with urllib.request.urlopen(req, timeout=600) as r:
        return zipfile.ZipFile(io.BytesIO(r.read()))


def rows(z, name):
    """DictReader over the first CSV in the zip whose file name is exactly `name`."""
    for info in z.infolist():
        if os.path.basename(info.filename) == name:
            with z.open(info) as f:
                yield from csv.DictReader(io.TextIOWrapper(f, encoding="utf-8-sig", newline=""))
            return


def has(z, name):
    return any(os.path.basename(i.filename) == name for i in z.infolist())


def clean(s):
    return " ".join((s or "").replace("\t", " ").replace("|", "/").replace("~", "-").split())


def num(s):
    try:
        return float(s)
    except (TypeError, ValueError):
        return None


def fmt(v):
    if v is None:
        return ""
    if v == 0:
        return "0"
    a = abs(v)
    s = f"{v:.0f}" if a >= 100 else f"{v:.1f}" if a >= 10 else f"{v:.2f}" if a >= 1 else f"{v:.3f}"
    if "." in s:
        s = s.rstrip("0").rstrip(".")
    return s


def amount_text(a):
    v = num(a)
    if v is None or v <= 0:
        return ""
    if abs(v - round(v)) < 1e-6:
        return str(int(round(v)))
    for whole_frac, txt in ((0.25, "1/4"), (0.5, "1/2"), (0.75, "3/4"), (1 / 3, "1/3"), (2 / 3, "2/3")):
        w = int(v)
        if abs((v - w) - whole_frac) < 0.01:
            return f"{w} {txt}" if w else txt
    return fmt(v)


def build_source(code, data_type, url, report):
    z = fetch(url)
    names = sorted(os.path.basename(i.filename) for i in z.infolist() if i.filename.endswith(".csv"))
    report.append(f"[{code}] files: {', '.join(names)}")

    units = {r["id"]: r["name"] for r in rows(z, "measure_unit.csv")} if has(z, "measure_unit.csv") else {}
    nutrient_names = {r["id"]: (r.get("name"), r.get("unit_name")) for r in rows(z, "nutrient.csv")}
    for key, ids, unit in NUTRIENTS:
        found = [f"{i}={nutrient_names.get(str(i))}" for i in ids]
        report.append(f"[{code}] {key}: {'; '.join(found)} (expect {unit})")

    categories = {}
    if code == "R" and has(z, "food_category.csv"):
        cats = {r["id"]: r.get("description", "") for r in rows(z, "food_category.csv")}
        food_cat = None
    else:
        cats = {}
    if code == "S" and has(z, "wweia_food_category.csv") and has(z, "survey_fndds_food.csv"):
        ww = {}
        for r in rows(z, "wweia_food_category.csv"):
            k = r.get("wweia_food_category") or r.get("wweia_food_category_code") or r.get("id")
            ww[k] = r.get("wweia_food_category_description") or r.get("description") or ""
        for r in rows(z, "survey_fndds_food.csv"):
            categories[r["fdc_id"]] = ww.get(r.get("wweia_category_code") or r.get("wweia_category_number") or "", "")

    foods = {}
    for r in rows(z, "food.csv"):
        if r.get("data_type") != data_type:
            continue
        fid = r["fdc_id"]
        cat = categories.get(fid) or cats.get(r.get("food_category_id") or "", "")
        foods[fid] = {"desc": clean(r["description"]), "cat": clean(cat), "n": {}, "portions": []}
    report.append(f"[{code}] foods: {len(foods)}")

    for name in ("food.csv", "food_nutrient.csv", "food_portion.csv"):
        for k, r in enumerate(rows(z, name)):
            report.append(f"[{code}] {name} row {k}: {dict(list(r.items())[:9])}")
            if k >= 1:
                break

    # FNDDS survey rows cite the legacy nutrient number (208 = energy) instead of the FDC id (1008).
    def norm(v):
        v = (v or "").strip()
        return v[:-2] if v.endswith(".0") else v

    nbr_to_id = {}
    for r in rows(z, "nutrient.csv"):
        if r.get("nutrient_nbr"):
            nbr_to_id[norm(r["nutrient_nbr"])] = norm(r["id"])
    wanted = {str(i) for _, ids, _ in NUTRIENTS for i in ids}
    seen_rows = matched_food = matched_both = 0
    for r in rows(z, "food_nutrient.csv"):
        seen_rows += 1
        fid = (r.get("fdc_id") or "").strip()
        nid = norm(r.get("nutrient_id"))
        if nid not in wanted and nid in nbr_to_id:
            nid = nbr_to_id[nid]
        f = foods.get(fid)
        if f is None:
            continue
        matched_food += 1
        if nid not in wanted:
            continue
        matched_both += 1
        v = num(r.get("amount"))
        if v is not None:
            f["n"][nid] = v
    report.append(f"[{code}] food_nutrient rows {seen_rows:,}; for kept foods {matched_food:,}; wanted nutrients {matched_both:,}")

    for r in rows(z, "food_portion.csv"):
        f = foods.get(r["fdc_id"])
        if f is None:
            continue
        g = num(r.get("gram_weight"))
        if not g or g <= 0:
            continue
        desc = clean(r.get("portion_description"))
        mod = clean(r.get("modifier"))
        if mod.isdigit():
            mod = ""
        unit = units.get(r.get("measure_unit_id") or "", "")
        if unit.lower() in ("undetermined", ""):
            unit = ""
        amt = amount_text(r.get("amount"))
        if desc:
            label = desc
        else:
            label = " ".join(p for p in (amt, unit, mod) if p)
        label = clean(label)
        if not label:
            continue
        seq = num(r.get("seq_num")) or 0
        f["portions"].append((seq, label, g))

    lines = []
    for fid, f in foods.items():
        vals = []
        for _, ids, _ in NUTRIENTS:
            v = next((f["n"][str(i)] for i in ids if str(i) in f["n"]), None)
            vals.append(fmt(v))
        if not vals[0]:  # no energy value: not useful for a calorie log
            continue
        seen = set()
        ports = []
        for _, label, g in sorted(f["portions"], key=lambda p: p[0]):
            if label.lower() in seen:
                continue
            seen.add(label.lower())
            ports.append(f"{label}~{fmt(g)}")
            if len(ports) >= 8:
                break
        lines.append("\t".join([fid, code, f["desc"], f["cat"], ",".join(vals), "|".join(ports)]))
    report.append(f"[{code}] kept: {len(lines)}")
    return lines


def main():
    report = []
    lines = []
    for code, data_type, url in SOURCES:
        lines += build_source(code, data_type, url, report)
    lines.sort(key=lambda l: (l.split("\t")[1], l.split("\t")[2].lower()))
    header = "#" + "\t".join(["fdc_id", "src", "description", "category", ",".join(k for k, _, _ in NUTRIENTS), "portions"])
    body = (header + "\n" + "\n".join(lines) + "\n").encode("utf-8")
    os.makedirs(os.path.dirname(OUT), exist_ok=True)
    with open(OUT, "wb") as raw:
        with gzip.GzipFile(fileobj=raw, mode="wb", compresslevel=9, mtime=0, filename="") as gz:
            gz.write(body)
    report.append(f"total foods: {len(lines)}; raw {len(body):,} bytes; gzipped {os.path.getsize(OUT):,} bytes")
    report.append("")
    report.append("samples:")
    import random
    rnd = random.Random(1)
    for l in rnd.sample(lines, min(40, len(lines))):
        report.append(l[:400])
    for needle in ("Burrito", "Egg, whole, fried", "Coffee, latte", "Pizza, cheese", "Banana, raw", "Chicken breast"):
        for l in lines:
            if needle.lower() in l.lower():
                report.append("match " + needle + ": " + l[:400])
                break
    with open(REPORT, "w") as f:
        f.write("\n".join(report) + "\n")
    print("\n".join(report[:60]))


if __name__ == "__main__":
    main()
