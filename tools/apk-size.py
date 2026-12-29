"""Écrit la taille de l'APK livré, et échoue au-delà du plafond (AJI-152).

Usage : python3 tools/apk-size.py app/build/outputs/apk/release/app-release-unsigned.apk
Écrit aussi le tableau dans $GITHUB_STEP_SUMMARY (page du job GitHub) quand la variable existe.
"""
import os
import sys
import zipfile
from collections import Counter

# 16,7 Mo le 2026-12-29. Relever le plafond est un choix à expliquer dans la PR.
CEILING = 18_000_000


def part(name):
    if name.startswith("lib/"):
        return "code natif (MapLibre, ML Kit)"
    if name.endswith(".dex"):
        return "code de l'app et des bibliothèques"
    if name.startswith("assets/"):
        return "modèles et fichiers joints"
    return "ressources et reste"


def mb(size):
    return f"{size / 1e6:.2f}".replace(".", ",") + " Mo"


def main(apk):
    size = os.path.getsize(apk)
    parts = Counter()
    with zipfile.ZipFile(apk) as archive:
        for info in archive.infolist():
            parts[part(info.filename)] += info.compress_size
    rows = [f"## Taille de l'APK : {mb(size)} (plafond {mb(CEILING)})", "", "| Partie | Taille |", "|---|---:|"]
    rows += [f"| {name} | {mb(total)} |" for name, total in parts.most_common()]
    text = "\n".join(rows) + "\n"
    print(text)
    summary = os.environ.get("GITHUB_STEP_SUMMARY")
    if summary:
        with open(summary, "a", encoding="utf-8") as file:
            file.write(text)
    if size > CEILING:
        print(f"::error::APK de {mb(size)}, au-dessus du plafond de {mb(CEILING)}.", file=sys.stderr)
        return 1
    return 0


if __name__ == "__main__":
    sys.exit(main(sys.argv[1]))
