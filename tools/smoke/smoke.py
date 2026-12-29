#!/usr/bin/env python3
"""Ouvre un APK de release sur un émulateur, comme une personne, et vérifie qu'il marche (AJI-147).

    tools/smoke/smoke.py <apk signé> <dossier pour les captures>

Les autres tests tournent sur du code non minifié, sans code natif. Celui-ci voit ce qu'ils ne voient pas : une classe
retirée par R8, une bibliothèque native absente. Parcours, avec des données inventées :
ouverture, création du carnet, lien partagé, visite, lecture d'un ticket de caisse (ML Kit), carte (MapLibre), relance.

Émulateur seulement (Android 13 ou plus récent), et seulement si Ajimi n'y est pas déjà : le script installe puis désinstalle l'app.
"""
import os
import re
import subprocess
import sys
import time
import xml.etree.ElementTree as ET

PACKAGE = "app.ajimi"
ACTIVITY = f"{PACKAGE}/.MainActivity"
RESTAURANT = "Le Bistrot Invente"
LINK = "https://www.google.com/maps/place/Le+Bistrot+Invente/@48.8566,2.3522,17z"
TICKET = os.path.join(os.path.dirname(os.path.abspath(__file__)), "ticket.png")
TOTAL = "42,50"
ON_PHONE = "/sdcard/Pictures/ajimi-smoke.png"
WAIT = 60  # secondes : un émulateur de CI est lent


class Failed(Exception):
    pass


def adb(*args, check=True, binary=False):
    result = subprocess.run(["adb", *args], capture_output=True, timeout=300)
    if check and result.returncode != 0:
        raise Failed(f"adb {' '.join(args)} : {result.stderr.decode(errors='replace').strip()}")
    return result.stdout if binary else result.stdout.decode(errors="replace").strip()


def shell(command, check=True):
    return adb("shell", command, check=check)


def nodes():
    """Ce qui est à l'écran, ou rien pendant une animation."""
    shell("rm -f /sdcard/smoke.xml; uiautomator dump /sdcard/smoke.xml", check=False)
    try:
        return list(ET.fromstring(adb("exec-out", "cat", "/sdcard/smoke.xml", check=False)).iter("node"))
    except ET.ParseError:
        return []


def matches(node, text):
    return any(re.fullmatch(text, node.get(name, "")) for name in ("text", "content-desc"))


def center(node):
    left, top, right, bottom = map(int, re.findall(r"-?\d+", node.get("bounds")))
    return (left + right) // 2, (top + bottom) // 2


def check_alive():
    crash = adb("logcat", "-b", "crash", "-d", check=False)
    if PACKAGE in crash:
        raise Failed("l'app a planté :\n" + crash)


def find(text, timeout=WAIT):
    """Le premier élément dont le texte ou la description est [text] (expression régulière)."""
    end = time.monotonic() + timeout
    while True:
        found = next((n for n in nodes() if matches(n, text)), None)
        check_alive()
        if found is not None:
            return found
        if time.monotonic() > end:
            raise Failed(f"« {text} » n'est pas apparu en {timeout} s")
        time.sleep(0.5)


def tap(text, timeout=WAIT):
    x, y = center(find(text, timeout))
    shell(f"input tap {x} {y}")


def scroll_to(text):
    """Fait défiler vers le bas jusqu'à [text]."""
    width, height = map(int, re.findall(r"\d+", shell("wm size"))[-2:])
    before = None
    for _ in range(14):
        node = next((n for n in nodes() if matches(n, text)), None)
        if node is not None:
            # Assez haut, ou tout en bas de la page : il ne bouge plus.
            if center(node)[1] < height * 0.9 or center(node) == before:
                return
            before = center(node)
        shell(f"input swipe {width // 2} {height * 7 // 10} {width // 2} {height * 4 // 10} 300")
        check_alive()
    raise Failed(f"« {text} » introuvable en défilant")


def write(field, text):
    tap(field)
    shell(f"input text '{text}'")
    shell("input keyevent KEYCODE_ESCAPE")  # referme le clavier, sans quitter l'écran


def start(extra=""):
    shell(f"am start -W -n {ACTIVITY} {extra}")


def pick_ticket():
    """Le sélecteur de photos d'Android : l'image poussée est la seule, ou la plus récente."""
    tap("Ticket depuis la galerie")
    tap(r"(Photo taken on .*|Media item.*|ajimi-smoke\.png)")
    # Certaines versions d'Android demandent de confirmer, les autres reviennent seules à l'app.
    node = find(r"(Done|Add|Add \(1\)|Total lu sur le ticket.*)")
    if not matches(node, "Total.*"):
        x, y = center(node)
        shell(f"input tap {x} {y}")


def journey(shot):
    start()
    find("Bienvenue dans Ajimi")
    shot("ouverture")
    write("Ton prénom", "Camille")
    scroll_to("Créer le carnet")
    tap("Créer le carnet")
    find("Restaurants")
    shot("carnet")

    # Un lien partagé remplit le nom et la position : il faut une épingle pour que la carte se charge.
    start(f"-a android.intent.action.SEND -t text/plain --es android.intent.extra.TEXT '{LINK}'")
    find(RESTAURANT)
    scroll_to("Enregistrer")
    tap("Enregistrer")
    scroll_to("Ajouter une visite")
    tap("Ajouter une visite")
    scroll_to("Ticket depuis la galerie")
    pick_ticket()
    find("Total lu sur le ticket.*")
    find(TOTAL)
    shot("ticket")
    scroll_to("Enregistrer")
    tap("Enregistrer")
    find("Ajouter une visite")
    tap("Retour")

    tap("Carte")
    # Le nom que MapLibre donne à sa vue, dans la langue de l'app ; puis le temps de dessiner, là où le code natif planterait.
    find(r"Affichage d.une carte créée avec MapLibre.*")
    time.sleep(10)
    check_alive()
    shot("carte")

    # Relancée, l'app relit ce qu'elle a écrit.
    shell(f"am force-stop {PACKAGE}")
    start()
    tap("Testés")
    find(RESTAURANT)
    shot("relance")


def main():
    apk, out = sys.argv[1], sys.argv[2]
    os.makedirs(out, exist_ok=True)
    if shell("getprop ro.boot.qemu") != "1" and shell("getprop ro.kernel.qemu") != "1":
        sys.exit("Émulateur seulement : ce script installe et désinstalle Ajimi.")
    if f"package:{PACKAGE}" in shell("pm list packages").split():
        sys.exit("Ajimi est déjà installé sur cet émulateur : je n'y touche pas.")

    def shot(name):
        with open(os.path.join(out, f"{name}.png"), "wb") as file:
            file.write(adb("exec-out", "screencap", "-p", binary=True, check=False))
        print(f"ok : {name}", flush=True)

    try:
        adb("logcat", "-b", "all", "-c", check=False)
        adb("install", apk)
        # Le parcours cherche les textes en français ; l'émulateur est en anglais, et l'app le suit (AJI-137).
        shell(f"cmd locale set-app-locales {PACKAGE} --user 0 --locales fr-FR")
        # Pas de fenêtre de permission au milieu du parcours : la position n'est pas ce qu'on essaie.
        shell(f"pm grant {PACKAGE} android.permission.ACCESS_COARSE_LOCATION", check=False)
        adb("push", TICKET, ON_PHONE)
        shell(f"am broadcast -a android.intent.action.MEDIA_SCANNER_SCAN_FILE -d file://{ON_PHONE}")
        journey(shot)
    except Failed as error:
        shot("echec")
        with open(os.path.join(out, "logcat.txt"), "w") as file:
            file.write(adb("logcat", "-d", check=False))
        print(f"::error::Essai de l'APK : {error}", flush=True)
        print("À l'écran : " + " | ".join(filter(None, (n.get("text") or n.get("content-desc") for n in nodes()))))
        sys.exit(1)
    finally:
        adb("uninstall", PACKAGE, check=False)
        shell(f"rm -f {ON_PHONE} /sdcard/smoke.xml", check=False)
    print("L'APK s'ouvre, lit un ticket et affiche la carte.")


if __name__ == "__main__":
    main()
