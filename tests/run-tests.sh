#!/usr/bin/env bash
# Test JVM della logica pura Krylo (SafeFileOps, ArchiveZip/Tar,
# ArchiveBrowser, IncomingUriPaths, UpdateLogic).
# Cerca java/kotlinc in: env, PATH, toolchain/ di android-app.
set -euo pipefail

TESTS_DIR="$(cd "$(dirname "${BASH_SOURCE[0]}")" && pwd)"
REPO_DIR="$(cd "$TESTS_DIR/.." && pwd)"
APP_DIR="$(cd "$REPO_DIR/.." && pwd)"
TOOLCHAIN_DIR="${KRYLO_TOOLCHAIN:-$APP_DIR/toolchain}"
SRC="$REPO_DIR/app/src/main/java/it/spaziolibero/app"

find_tool() {
    # $1 = nome binario, $2 = override env (puo' essere vuoto)
    if [ -n "${2:-}" ] && [ -x "$2" ]; then echo "$2"; return 0; fi
    if command -v "$1" >/dev/null 2>&1; then command -v "$1"; return 0; fi
    if [ -d "$TOOLCHAIN_DIR" ]; then
        local found
        found="$(find "$TOOLCHAIN_DIR" -type f -name "$1" -perm -u+x 2>/dev/null | sort | head -n 1)"
        if [ -n "$found" ]; then echo "$found"; return 0; fi
    fi
    return 1
}

JAVA_BIN="$(find_tool java "${JAVA_BIN:-}")" || {
    echo "ERRORE: java non trovato (PATH, JAVA_BIN, $TOOLCHAIN_DIR)." >&2; exit 1; }
KOTLINC_BIN="$(find_tool kotlinc "${KOTLINC_BIN:-}")" || {
    echo "ERRORE: kotlinc non trovato (PATH, KOTLINC_BIN, $TOOLCHAIN_DIR)." >&2; exit 1; }

# kotlinc ha bisogno di un JDK coerente: deriva JAVA_HOME dal java trovato.
if [ -z "${JAVA_HOME:-}" ]; then
    JAVA_HOME="$(cd "$(dirname "$JAVA_BIN")/.." && pwd)"
    export JAVA_HOME
fi
export PATH="$(dirname "$JAVA_BIN"):$(dirname "$KOTLINC_BIN"):$PATH"

WORK="$(mktemp -d)"
trap 'rm -rf "$WORK"' EXIT

XZ_JAR="$(ls "$REPO_DIR"/libs/xz-*.jar 2>/dev/null | head -n 1)"
if [ -z "$XZ_JAR" ]; then
    echo "ERRORE: jar xz non trovato in $REPO_DIR/libs." >&2; exit 1
fi

echo "Compilo i test con $KOTLINC_BIN ..."
"$KOTLINC_BIN" \
    "$SRC/SafeFileOps.kt" \
    "$SRC/ArchiveZip.kt" \
    "$SRC/ArchiveBrowser.kt" \
    "$SRC/IncomingUriPaths.kt" \
    "$SRC/UpdateChecker.kt" \
    "$TESTS_DIR/KryloLogicTest.kt" \
    -cp "$XZ_JAR" -include-runtime -d "$WORK/krylo-tests.jar"

echo "Eseguo i test ..."
"$JAVA_BIN" -cp "$WORK/krylo-tests.jar:$XZ_JAR" it.spaziolibero.app.KryloLogicTestKt
