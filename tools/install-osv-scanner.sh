#!/usr/bin/env bash
# Installe OSV-Scanner dans le dossier donné (CI, Linux x64) : binaire officiel, version publiée depuis
# plus de deux semaines, vérifié par son empreinte.
set -euo pipefail
version=2.7.0
sha256=160c6253e2922e9e0a6a9771c5c4c40a4b3c6090b34a3cdd5e80c96cc2e4218b
cd "$1"
curl -sSfL -o osv-scanner "https://github.com/google/osv-scanner/releases/download/v$version/osv-scanner_linux_amd64"
echo "$sha256  osv-scanner" | sha256sum -c -
chmod +x osv-scanner
