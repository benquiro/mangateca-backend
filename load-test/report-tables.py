#!/usr/bin/env python3
"""Extrae las estadisticas por grupo y por peticion del informe HTML de Gatling (feature 025).

Gatling 3.16 ya no escribe js/stats.json: cada pagina req_*.html y group_*.html del informe lleva su tabla de
estadisticas ("Gatling Stats - <ruta>"). Uso (solo biblioteca estandar):

    python3 -I load-test/report-tables.py [DIRECTORIO_DEL_INFORME]          # tabla Markdown de todo
    python3 -I load-test/report-tables.py --p95 "browse" [DIRECTORIO]       # p95 (ms) de una ruta

Sin directorio, usa el informe mas reciente de target/gatling/. La ruta es la de Gatling, p. ej. "browse",
"browse / repeat" o "browse / repeat / list".
"""
import glob
import html
import os
import re
import sys


def latest_report():
    reports = [d for d in glob.glob("target/gatling/*/") if os.path.isfile(os.path.join(d, "index.html"))]
    if not reports:
        sys.exit("No hay informes en target/gatling/")
    return max(reports, key=os.path.getmtime)


def text_of(page):
    page = re.sub(r"<script.*?</script>|<style.*?</style>", "", page, flags=re.S)
    page = re.sub(r"<[^>]+>", "|", page)
    page = re.sub(r"\s*\|\s*(\|\s*)*", "|", page)
    return html.unescape(page)


def row(text, label):
    match = re.search(r"\|" + re.escape(label) + r"\|([^|]+)\|([^|]+)\|([^|]+)", text)
    return match.groups() if match else None


def number(value):
    try:
        return float(value.replace(",", ""))
    except (ValueError, AttributeError):
        return None


def parse(directory):
    entries = []
    for name in sorted(os.listdir(directory)):
        if not (name.startswith("req_") or name.startswith("group_")) or not name.endswith(".html"):
            continue
        with open(os.path.join(directory, name), encoding="utf-8") as handle:
            text = text_of(handle.read())
        title = re.search(r"Gatling Stats - ([^|]+)\|", text)
        count = row(text, "Total count")
        if not title or not count:
            continue
        total, _ok, ko = (number(v) for v in count)
        rate = row(text, "Mean count/s")
        entries.append({
            "path": title.group(1).strip(),
            "kind": "group" if name.startswith("group_") else "request",
            "count": int(total),
            "errors": 100.0 * ko / total if total else 0.0,
            "rate": number(rate[0]) if rate else None,
            "p50": number(row(text, "50th percentile")[0]),
            "p95": number(row(text, "95th percentile")[0]),
            "p99": number(row(text, "99th percentile")[0]),
            "max": number(row(text, "Max")[0]),
        })
    return entries


def main(argv):
    p95_path = None
    if argv and argv[0] == "--p95":
        p95_path = argv[1]
        argv = argv[2:]
    directory = argv[0] if argv else latest_report()
    entries = parse(directory)
    if p95_path is not None:
        match = [e for e in entries if e["path"] == p95_path and e["kind"] == "group"]
        print(f"{match[0]['p95']:g}" if match else "n/a")
        return
    print("| Ruta | Tipo | Peticiones | Err. % | req/s | p50 ms | p95 ms | p99 ms | max ms |")
    print("|---|---|---:|---:|---:|---:|---:|---:|---:|")
    for e in sorted(entries, key=lambda e: (e["path"].split(" / ")[0] == "warmup", e["path"])):
        rate = "-" if e["rate"] is None else f"{e['rate']:.2f}"
        print(f"| {e['path']} | {e['kind']} | {e['count']} | {e['errors']:.2f} | {rate} | {e['p50']:g} | "
              f"{e['p95']:g} | {e['p99']:g} | {e['max']:g} |")


if __name__ == "__main__":
    main(sys.argv[1:])
