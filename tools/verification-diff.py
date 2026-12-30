"""Refuse qu'une empreinte déjà notée dans gradle/verification-metadata.xml change (AJI-150).

Usage : python3 tools/verification-diff.py <ancien fichier> gradle/verification-metadata.xml
Une version publiée ne change pas de contenu : une autre empreinte veut dire que quelqu'un l'a remplacée. Ajouter ou retirer
une version est permis. Assouplir la vérification elle-même (nouvelle exception, contrôle coupé) est refusé aussi.
"""
import sys
import xml.etree.ElementTree as ET


def tag(element):
    return element.tag.rsplit("}", 1)[-1]


def read(path):
    """Les empreintes par artefact, et les réglages de la vérification."""
    hashes, settings = {}, set()
    for part in ET.parse(path).getroot():
        if tag(part) == "configuration":
            for element in part.iter():
                if element is not part and (element.attrib or (element.text or "").strip()):
                    settings.add((tag(element), (element.text or "").strip(), tuple(sorted(element.attrib.items()))))
            continue
        for component in part:
            for artifact in component:
                name = ":".join(component.get(key, "") for key in ("group", "name", "version")) + " " + artifact.get("name", "")
                # Toutes les sortes d'empreintes, et « also-trust », qui en accepte une seconde.
                found = {(tag(e), e.get("value")) for e in artifact.iter() if e.get("value")}
                hashes.setdefault(name, set()).update(found)
    return hashes, settings


def main(old_path, new_path):
    (old, old_settings), (new, new_settings) = read(old_path), read(new_path)
    if not old or not new:
        raise SystemExit("Aucune empreinte lue : le fichier a changé de forme ?")
    problems = [f"{name} : empreinte changée" for name in sorted(old.keys() & new.keys()) if old[name] != new[name]]
    problems += [f"{name} : ajouté sans empreinte SHA-256" for name in sorted(new.keys() - old.keys()) if "sha256" not in dict(new[name])]
    problems += [f"réglage de la vérification changé : {setting}" for setting in sorted(old_settings ^ new_settings)]
    for problem in problems:
        print(f"::error::{problem}")
    print(f"Artefacts : {len(new)}, dont {len(new.keys() - old.keys())} ajoutés et {len(old.keys() - new.keys())} retirés.")
    return 1 if problems else 0


if __name__ == "__main__":
    sys.exit(main(*sys.argv[1:3]))
