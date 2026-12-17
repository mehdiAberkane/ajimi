"""Résume la couverture des tests unitaires (rapports JaCoCo) et échoue si un module passe sous son seuil.

Usage : tools/firestore-emulator.sh ./gradlew :sync:firestoreTest, puis ./gradlew coverage && python3 tools/coverage.py
(sans l'émulateur, le transport Firebase de sync ne compte pas comme testé)
Écrit aussi le tableau dans $GITHUB_STEP_SUMMARY (page du job GitHub) quand la variable existe.
"""
import os
import sys
import xml.etree.ElementTree as ET

# Seuils de lignes couvertes, en % : le niveau mesuré le 2026-12-14, arrondi au point inférieur.
# À relever quand la couverture monte ; les baisser est un choix à expliquer dans la PR.
MODULES = {
    "domain": ("domain/build/reports/jacoco/test/jacocoTestReport.xml", 98),
    "sync": ("sync/build/reports/jacoco/test/jacocoTestReport.xml", 95),
    "server": ("server/build/reports/jacoco/test/jacocoTestReport.xml", 85),
    "app": ("app/build/reports/coverage/test/debug/report.xml", 17),
}


def generated(name):
    """Code écrit par Room, Hilt ou Dagger : AppDatabase_Impl.kt, Hilt_MainActivity.java, X_Factory.java…"""
    return "_" in name or name.startswith("Dagger")


def count(report):
    """Lignes et branches couvertes / totales, hors code généré."""
    totals = {"LINE": [0, 0], "BRANCH": [0, 0]}
    for source in ET.parse(report).getroot().iter("sourcefile"):
        if generated(source.get("name")):
            continue
        for counter in source.findall("counter"):
            if counter.get("type") in totals:
                covered, missed = int(counter.get("covered")), int(counter.get("missed"))
                totals[counter.get("type")][0] += covered
                totals[counter.get("type")][1] += covered + missed
    return totals


def percent(pair):
    if not pair[1]:
        raise SystemExit("Rapport de couverture vide : les tests ont-ils tourné ?")
    return 100.0 * pair[0] / pair[1]


def main():
    rows = [
        "## Couverture des tests unitaires",
        "",
        "| Module | Lignes | % lignes | Seuil | % branches |",
        "|---|---:|---:|---:|---:|",
    ]
    failures = []
    for module, (report, minimum) in MODULES.items():
        totals = count(report)
        lines = percent(totals["LINE"])
        rows.append(
            f"| `{module}` | {totals['LINE'][0]} / {totals['LINE'][1]} | {lines:.1f} | {minimum} | {percent(totals['BRANCH']):.1f} |"
        )
        if lines < minimum:
            failures.append(f"{module} : {lines:.2f} % des lignes couvertes, sous le seuil de {minimum} %.")
    text = "\n".join(rows) + "\n"
    print(text)
    summary = os.environ.get("GITHUB_STEP_SUMMARY")
    if summary:
        with open(summary, "a", encoding="utf-8") as file:
            file.write(text)
    for failure in failures:
        print(f"::error::{failure}" if os.environ.get("GITHUB_ACTIONS") else failure, file=sys.stderr)
    return 1 if failures else 0


if __name__ == "__main__":
    sys.exit(main())
