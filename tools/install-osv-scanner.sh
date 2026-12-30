#!/usr/bin/env bash
# Installe OSV-Scanner dans le dossier donné (CI, Linux x64) : binaire officiel, version publiée depuis
# plus de deux semaines, vérifié par son empreinte.
set -euo pipefail
version=2.7.1
sha256=fb7dab19a8bd9bbe5c3189f09d4b7ee1820c9553a23bac202648a56efd2f6ee8
cd "$1"
curl -sSfL --retry 4 --retry-all-errors -o osv-scanner "https://github.com/google/osv-scanner/releases/download/v$version/osv-scanner_linux_amd64"
echo "$sha256  osv-scanner" | sha256sum -c -
chmod +x osv-scanner
