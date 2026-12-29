#!/usr/bin/env python3
"""Outils figés à la main, que Dependabot ne suit pas (AJI-149) : dit lesquels ont une version plus récente.

    tools/tool-updates.py

Une version ne compte qu'après deux semaines : le temps qu'une version piégée soit retirée.
Code 0 : tout est à jour, ou écarté exprès (HELD) ; 1 : un outil est en retard ; 2 : une version n'a pas pu être lue.
N'installe et ne change rien. Lancé chaque mois par .github/workflows/tools.yml.
"""

import json
import os
import re
import sys
import urllib.request
from datetime import datetime, timedelta, timezone
from email.utils import parsedate_to_datetime
from pathlib import Path

REPO = Path(__file__).resolve().parent.parent
MIN_AGE = timedelta(days=14)
EMULATORS = "https://raw.githubusercontent.com/firebase/firebase-tools/master/src/emulator/downloadableEmulatorInfo.json"


def fetch(url, method="GET"):
    headers = {"User-Agent": "Ajimi-CI"}
    token = os.environ.get("GITHUB_TOKEN")
    if token and url.startswith("https://api.github.com/"):
        headers["Authorization"] = f"Bearer {token}"
    return urllib.request.urlopen(urllib.request.Request(url, headers=headers, method=method), timeout=30)


def number(version):
    return tuple(int(part) for part in version.split("."))


def stable(version):
    return re.fullmatch(r"\d+(\.\d+)*", version) is not None


def github(repository):
    """Versions publiées sur GitHub, avec leur date."""
    releases = json.load(fetch(f"https://api.github.com/repos/{repository}/releases?per_page=50"))
    return [
        (release["tag_name"].removeprefix("v"), datetime.fromisoformat(release["published_at"]))
        for release in releases
        if not release["draft"] and not release["prerelease"]
    ]


def pypi(package):
    """Versions publiées sur PyPI et non retirées, avec leur date."""
    releases = json.load(fetch(f"https://pypi.org/pypi/{package}/json"))["releases"]
    return [
        (version, datetime.fromisoformat(files[0]["upload_time_iso_8601"]))
        for version, files in releases.items()
        if files and not files[0]["yanked"]
    ]


def firestore():
    """La version de l'émulateur que donne l'outil Firebase, avec la date de son fichier."""
    emulator = json.load(fetch(EMULATORS))["firestore"]
    published = fetch(emulator["remoteUrl"], method="HEAD").headers["Last-Modified"]
    return [(emulator["version"], parsedate_to_datetime(published))]


# Nom, fichier qui fige la version, motif qui la lit, versions publiées.
TOOLS = [
    ("gitleaks", ".github/workflows/ci.yml", r"/gitleaks/releases/download/v([\d.]+)/", lambda: github("gitleaks/gitleaks")),
    ("osv-scanner", "tools/install-osv-scanner.sh", r"(?m)^version=([\d.]+)$", lambda: github("google/osv-scanner")),
    ("émulateur Firestore", "tools/firestore-emulator.sh", r"(?m)^version=([\d.]+)$", firestore),
    ("mobsfscan", "tools/mobsfscan-requirements.in", r"(?m)^mobsfscan==([\d.]+)$", lambda: pypi("mobsfscan")),
]


# Versions écartées exprès, avec la raison : affichées sans échec. La version suivante, elle, sera signalée.
HELD = {
    "émulateur Firestore": ("1.23.0", "demande Java 25, le projet est en Java 21"),
}


def newest(versions, now):
    """La plus haute version stable publiée depuis au moins deux semaines, ou None."""
    ready = [version for version, published in versions if stable(version) and now - published >= MIN_AGE]
    return max(ready, key=number, default=None)


def main():
    now = datetime.now(timezone.utc)
    late = unread = False
    for name, path, pattern, versions in TOOLS:
        try:
            pinned = re.search(pattern, (REPO / path).read_text(encoding="utf-8")).group(1)
            latest = newest(versions(), now)
        except (OSError, ValueError, KeyError, TypeError, AttributeError) as error:
            print(f"?  {name} : version illisible ({type(error).__name__}: {error})")
            unread = True
            continue
        held, reason = HELD.get(name, (None, None))
        if latest and latest == held and number(latest) > number(pinned):
            print(f"ok {name} : {pinned}, {latest} écartée ({reason})")
        elif latest and number(latest) > number(pinned):
            print(f"-> {name} : {pinned} figée, {latest} disponible ({path})")
            late = True
        else:
            print(f"ok {name} : {pinned}")
    return 2 if unread else 1 if late else 0


if __name__ == "__main__":
    sys.exit(main())
