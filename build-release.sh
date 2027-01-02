#!/usr/bin/env bash
# Build stable Krylo Manager: niente INTERNET, firma release-key fuori repo.
# Uso: ./build-release.sh [versionCode] [versionName]
# Senza argomenti: stable da version.properties. Argomenti diversi
# dalla stable dichiarata li' vengono rifiutati da build.sh.
# Logica condivisa in build.sh (modalita' release): vedi i commenti li'.
set -euo pipefail
SCRIPT_DIR="$(cd "$(dirname "${BASH_SOURCE[0]}")" && pwd)"
KRYLO_BUILD_MODE=release exec "$SCRIPT_DIR/build.sh" "$@"
