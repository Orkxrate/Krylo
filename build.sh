#!/usr/bin/env bash
# Build Krylo Manager SENZA Gradle: aapt2 + kotlinc + d8 + zipalign + apksigner.
#
# Uso:
#   ./build.sh [versionCode] [versionName]     canary/beta
#   ./build-release.sh [versionCode] [versionName]   stable
# Senza argomenti usa version.properties (unica fonte di verita'
# della versione, condivisa con app/build.gradle): beta per build.sh,
# stable per build-release.sh. Una build release con versione diversa
# da quella stable dichiarata in version.properties viene rifiutata:
# prima si aggiorna quel file, poi si compila.
#
# Regole:
# - versionCode monotono su un'unica sequenza tra canali, in ordine di
#   pubblicazione; valori bassi/default (vc1) sono rifiutati.
# - canary/beta: INTERNET iniettata solo nel manifest di staging (update
#   checker GitHub), firma con chiave debug/canary fuori repo.
# - stable: niente INTERNET (verificato nel manifest e nell'APK finale),
#   firma con release-key/ fuori repo.
# - password keystore: lette da file fuori repo in variabili d'ambiente e
#   passate ad apksigner/keytool SOLO via env: (mai argv, mai stampate).
# - libs/*.jar verificati contro libs/SHA256SUMS prima di compilare.
# - firma APK verificata (apksigner verify) e, se configurato un digest
#   atteso (KRYLO_EXPECTED_CERT_SHA256 o expected-cert-sha256.txt accanto
#   allo script / nella cartella chiave), confrontata: mismatch = niente APK.
# - toolchain cercata in env, PATH e ./toolchain/ (JDK, Kotlin, Android SDK):
#   se manca qualcosa lo script fallisce dicendo cosa e dove ha cercato.
#
# Override utili (env): KRYLO_TOOLCHAIN, JAVA_BIN, KOTLINC_BIN, AAPT2_BIN,
# APKSIGNER_BIN, ZIPALIGN_BIN, D8_BIN, ANDROID_JAR, KRYLO_OUT_DIR,
# KRYLO_KEYSTORE, KRYLO_KEY_ALIAS, KRYLO_KEYSTORE_PASSWORD_FILE,
# KRYLO_KEY_PASSWORD_FILE, KRYLO_EXPECTED_CERT_SHA256.
set -euo pipefail

MODE="${KRYLO_BUILD_MODE:-canary}"
SCRIPT_DIR="$(cd "$(dirname "${BASH_SOURCE[0]}")" && pwd)"
# Layout supportati: script in android-app/ con repo in SpazioLibero/,
# oppure script nella root del repo (chiavi/toolchain nella cartella padre,
# sempre fuori dal repo pubblicato).
if [ -d "$SCRIPT_DIR/app/src/main" ]; then
    REPO_DIR="$SCRIPT_DIR"
    APP_DIR="$(cd "$SCRIPT_DIR/.." && pwd)"
else
    REPO_DIR="$SCRIPT_DIR/SpazioLibero"
    APP_DIR="$SCRIPT_DIR"
fi
TOOLCHAIN_DIR="${KRYLO_TOOLCHAIN:-$APP_DIR/toolchain}"
OUT_DIR="${KRYLO_OUT_DIR:-$REPO_DIR/build/outputs}"
MIN_VERSION_CODE_EXCLUSIVE=209

die() { echo "ERRORE: $*" >&2; exit 1; }
info() { echo "==> $*"; }

# ---------- argomenti e guardie versione ----------
VERSION_FILE="$REPO_DIR/version.properties"
[ -f "$VERSION_FILE" ] || die "manca $VERSION_FILE (fonte unica della versione)"
version_prop() {
    sed -n "s/^$1=//p" "$VERSION_FILE" | head -n 1 | tr -d '\r'
}
STABLE_VC="$(version_prop stableVersionCode)"
STABLE_VN="$(version_prop stableVersionName)"
BETA_VC="$(version_prop betaVersionCode)"
BETA_VN="$(version_prop betaVersionName)"
[ -n "$STABLE_VC" ] && [ -n "$STABLE_VN" ] && [ -n "$BETA_VC" ] && [ -n "$BETA_VN" ] \
    || die "version.properties incompleto: servono stableVersionCode/Name e betaVersionCode/Name."
VC="${1:-}"
VN="${2:-}"
if [ "$MODE" = "canary" ]; then
    VC="${VC:-$BETA_VC}"
    VN="${VN:-$BETA_VN}"
elif [ "$MODE" = "release" ]; then
    VC="${VC:-$STABLE_VC}"
    VN="${VN:-$STABLE_VN}"
    if [ "$VC" != "$STABLE_VC" ] || [ "$VN" != "$STABLE_VN" ]; then
        die "build release $VN vc$VC diversa da version.properties (stable $STABLE_VN vc$STABLE_VC): aggiorna prima version.properties."
    fi
else
    die "KRYLO_BUILD_MODE non valido: $MODE (canary|release)"
fi
case "$VC" in
    ''|*[!0-9]*) die "versionCode non numerico: '$VC'" ;;
esac
if [ "$VC" -le "$MIN_VERSION_CODE_EXCLUSIVE" ]; then
    die "versionCode $VC rifiutato: deve essere > $MIN_VERSION_CODE_EXCLUSIVE. Niente build con versionCode basso/default."
fi
if ! printf '%s' "$VN" | grep -Eq '^[0-9]+\.[0-9]+\.[0-9]+([-.+][A-Za-z0-9.-]+)?$'; then
    die "versionName non valido: '$VN' (atteso es. 1.6.50-canary o 2.0.6)"
fi
VN_LOWER="$(printf '%s' "$VN" | tr '[:upper:]' '[:lower:]')"
if [ "$MODE" = "canary" ]; then
    case "$VN_LOWER" in
        *canary*|*beta*) : ;;
        *) die "build canary/beta: versionName deve contenere 'canary' o 'beta' (ricevuto '$VN'). Per la stable usa build-release.sh." ;;
    esac
else
    case "$VN_LOWER" in
        *canary*|*beta*) die "build release: versionName '$VN' sembra canary/beta. Usa build.sh." ;;
        *) : ;;
    esac
fi

[ -d "$REPO_DIR/app/src/main" ] || die "repo non trovato in $REPO_DIR"
mkdir -p "$OUT_DIR"

# ---------- scoperta toolchain ----------
find_tool() {
    # $1 nome, $2 override env
    if [ -n "${2:-}" ]; then
        [ -x "$2" ] || die "override per $1 non eseguibile: $2"
        echo "$2"; return 0
    fi
    if command -v "$1" >/dev/null 2>&1; then command -v "$1"; return 0; fi
    local base
    for base in "$TOOLCHAIN_DIR" "$REPO_DIR/toolchain"; do
        if [ -d "$base" ]; then
            local found
            found="$(find "$base" -type f -name "$1" -perm -u+x 2>/dev/null | sort | head -n 1)"
            if [ -n "$found" ]; then echo "$found"; return 0; fi
        fi
    done
    return 1
}

MISSING=""
JAVA_BIN_FOUND="$(find_tool java "${JAVA_BIN:-}")" || MISSING="$MISSING java"
JAVAC_BIN="$(find_tool javac "${JAVAC_BIN:-}")" || MISSING="$MISSING javac"
KEYTOOL_BIN="$(find_tool keytool "${KEYTOOL_BIN:-}")" || MISSING="$MISSING keytool"
JAR_BIN="$(find_tool jar "${JAR_BIN:-}")" || MISSING="$MISSING jar"
KOTLINC_BIN_FOUND="$(find_tool kotlinc "${KOTLINC_BIN:-}")" || MISSING="$MISSING kotlinc"
AAPT2_BIN_FOUND="$(find_tool aapt2 "${AAPT2_BIN:-}")" || MISSING="$MISSING aapt2"
APKSIGNER_BIN_FOUND="$(find_tool apksigner "${APKSIGNER_BIN:-}")" || MISSING="$MISSING apksigner"
ZIPALIGN_BIN_FOUND="$(find_tool zipalign "${ZIPALIGN_BIN:-}")" || MISSING="$MISSING zipalign"
D8_BIN_FOUND="$(find_tool d8 "${D8_BIN:-}")" || MISSING="$MISSING d8"

# android.jar: override, ANDROID_HOME/SDK_ROOT, toolchain (preferisci android-34)
ANDROID_JAR_FOUND="${ANDROID_JAR:-}"
if [ -z "$ANDROID_JAR_FOUND" ]; then
    for base in "${ANDROID_HOME:-}" "${ANDROID_SDK_ROOT:-}" "$TOOLCHAIN_DIR" "$REPO_DIR/toolchain"; do
        [ -n "$base" ] && [ -d "$base" ] || continue
        ANDROID_JAR_FOUND="$(find "$base" -path '*/platforms/android-34/android.jar' -type f 2>/dev/null | sort | head -n 1)"
        [ -n "$ANDROID_JAR_FOUND" ] && break
        ANDROID_JAR_FOUND="$(find "$base" -path '*/platforms/android-*/android.jar' -type f 2>/dev/null | sort -V | tail -n 1)"
        [ -n "$ANDROID_JAR_FOUND" ] && break
    done
fi
[ -n "$ANDROID_JAR_FOUND" ] && [ -f "$ANDROID_JAR_FOUND" ] || MISSING="$MISSING android.jar"

if [ -n "$MISSING" ]; then
    die "toolchain incompleta, mancano:$MISSING
Cercati in: override env (JAVA_BIN/KOTLINC_BIN/AAPT2_BIN/APKSIGNER_BIN/ZIPALIGN_BIN/D8_BIN/ANDROID_JAR), PATH, $TOOLCHAIN_DIR (ricorsivo), ANDROID_HOME/ANDROID_SDK_ROOT.
Installa JDK 17+, Kotlin compiler e Android SDK (platform android-34 + build-tools con aapt2/apksigner/zipalign/d8) in $TOOLCHAIN_DIR oppure esporta gli override."
fi

JAVA_BIN="$JAVA_BIN_FOUND"
KOTLINC_BIN="$KOTLINC_BIN_FOUND"
AAPT2_BIN="$AAPT2_BIN_FOUND"
APKSIGNER_BIN="$APKSIGNER_BIN_FOUND"
ZIPALIGN_BIN="$ZIPALIGN_BIN_FOUND"
D8_BIN="$D8_BIN_FOUND"
ANDROID_JAR="$ANDROID_JAR_FOUND"

if [ -z "${JAVA_HOME:-}" ]; then
    JAVA_HOME="$(cd "$(dirname "$JAVA_BIN")/.." && pwd)"
    export JAVA_HOME
fi
export PATH="$(dirname "$JAVA_BIN"):$(dirname "$KOTLINC_BIN"):$(dirname "$AAPT2_BIN"):$PATH"

info "Modalita': $MODE  versionCode=$VC  versionName=$VN"
info "java:     $JAVA_BIN"
info "kotlinc:  $KOTLINC_BIN"
info "aapt2:    $AAPT2_BIN"
info "android.jar: $ANDROID_JAR"

# ---------- checksum librerie ----------
[ -f "$REPO_DIR/libs/SHA256SUMS" ] || die "manca $REPO_DIR/libs/SHA256SUMS"
info "Verifico checksum libs/*.jar ..."
(
    cd "$REPO_DIR/libs"
    sha256sum -c SHA256SUMS >/dev/null || die "checksum libs non corrispondono a SHA256SUMS"
    # Ogni jar presente deve essere elencato, e viceversa.
    for jar in *.jar; do
        grep -q "  $jar\$" SHA256SUMS || die "jar non elencato in SHA256SUMS: $jar"
    done
)
LIBS_CP="$(ls "$REPO_DIR"/libs/*.jar | paste -sd: -)"
# shellcheck disable=SC2207
LIBS_JARS=($(ls "$REPO_DIR"/libs/*.jar))

# ---------- manifest di staging ----------
WORK="$(mktemp -d)"
cleanup() {
    rm -rf "$WORK"
    unset KRYLO_KS_PASS KRYLO_KEY_PASS || true
}
trap cleanup EXIT

SRC_MANIFEST="$REPO_DIR/app/src/main/AndroidManifest.xml"
STAGED_MANIFEST="$WORK/AndroidManifest.xml"
cp "$SRC_MANIFEST" "$STAGED_MANIFEST"

if grep -q 'android.permission.FOREGROUND_SERVICE' "$STAGED_MANIFEST"; then
    die "il manifest dichiara FOREGROUND_SERVICE ma nessun service esiste: rimuovila dal manifest sorgente."
fi
if grep -q 'android.permission.INTERNET' "$STAGED_MANIFEST"; then
    die "il manifest sorgente contiene INTERNET: la stable deve essere senza rete, la canary la inietta da qui. Rimuovila dal manifest sorgente."
fi
if [ "$MODE" = "canary" ]; then
    # INTERNET solo canary/beta (update checker GitHub), solo nello staging.
    sed -i 's|</manifest>|    <uses-permission android:name="android.permission.INTERNET" />\n</manifest>|' "$STAGED_MANIFEST"
    grep -q 'android.permission.INTERNET' "$STAGED_MANIFEST" || die "iniezione INTERNET canary fallita"
    info "Manifest staging canary: INTERNET iniettata (solo questa build)."
else
    info "Manifest staging release: nessuna INTERNET."
fi

# ---------- risorse + APK senza dex ----------
info "aapt2 compile/link ..."
"$AAPT2_BIN" compile --dir "$REPO_DIR/app/src/main/res" -o "$WORK/compiled-res.zip"
"$AAPT2_BIN" link \
    -o "$WORK/unsigned.apk" \
    -I "$ANDROID_JAR" \
    --manifest "$STAGED_MANIFEST" \
    -A "$REPO_DIR/app/src/main/assets" \
    --java "$WORK/gen" \
    --version-code "$VC" \
    --version-name "$VN" \
    --min-sdk-version 26 \
    --target-sdk-version 34 \
    "$WORK/compiled-res.zip"

# ---------- compilazione Kotlin (+ R.java) ----------
mkdir -p "$WORK/classes" "$WORK/dex"
R_JAVA="$(find "$WORK/gen" -name 'R.java' | head -n 1)"
[ -n "$R_JAVA" ] || die "R.java non generato da aapt2"
"$JAVAC_BIN" -source 17 -target 17 -d "$WORK/classes" "$R_JAVA" 2>/dev/null \
    || "$JAVAC_BIN" -d "$WORK/classes" "$R_JAVA"

info "kotlinc ..."
# shellcheck disable=SC2207
KT_SOURCES=($(find "$REPO_DIR/app/src/main/java" -name '*.kt' | sort))
# Canale: i sorgenti restano beta (STABLE_CHANNEL=false). La build stable
# compila una COPIA di staging di MainActivity.kt con STABLE_CHANNEL=true
# e marker stable; i sorgenti beta non vengono mai sporcati. Guardia:
# esattamente una dichiarazione, valore atteso per la modalita'.
MAIN_KT="$REPO_DIR/app/src/main/java/it/spaziolibero/app/MainActivity.kt"
[ "$(grep -c 'private const val STABLE_CHANNEL =' "$MAIN_KT")" -eq 1 ] \
    || die "dichiarazione STABLE_CHANNEL non univoca in MainActivity.kt"
[ "$(grep -c 'private const val CHANNEL_MARKER =' "$MAIN_KT")" -eq 1 ] \
    || die "dichiarazione CHANNEL_MARKER non univoca in MainActivity.kt"
grep -q 'private const val STABLE_CHANNEL = false' "$MAIN_KT" \
    || die "sorgenti non beta: STABLE_CHANNEL deve essere false nel repo"
grep -q 'private const val CHANNEL_MARKER = "krylo-channel:beta"' "$MAIN_KT" \
    || die "sorgenti non beta: CHANNEL_MARKER deve essere krylo-channel:beta nel repo"
if [ "$MODE" = "release" ]; then
    mkdir -p "$WORK/staged-src"
    STAGED_MAIN="$WORK/staged-src/MainActivity.kt"
    sed -e 's/private const val STABLE_CHANNEL = false/private const val STABLE_CHANNEL = true/' \
        -e 's/private const val CHANNEL_MARKER = "krylo-channel:beta"/private const val CHANNEL_MARKER = "krylo-channel:stable"/' \
        "$MAIN_KT" > "$STAGED_MAIN"
    grep -q 'private const val STABLE_CHANNEL = true' "$STAGED_MAIN" \
        || die "staging stable fallito: STABLE_CHANNEL non true"
    grep -q 'private const val CHANNEL_MARKER = "krylo-channel:stable"' "$STAGED_MAIN" \
        || die "staging stable fallito: marker non stable"
    if grep -q 'STABLE_CHANNEL = false\|krylo-channel:beta' "$STAGED_MAIN"; then
        die "staging stable sporco: resta un riferimento al canale beta"
    fi
    KT_SOURCES=("${KT_SOURCES[@]/$MAIN_KT/$STAGED_MAIN}")
    info "Canale stable: staging STABLE_CHANNEL=true, sorgenti beta intatti."
else
    info "Canale beta/canary: STABLE_CHANNEL=false dai sorgenti."
fi
[ "${#KT_SOURCES[@]}" -gt 0 ] || die "nessun sorgente Kotlin trovato"
"$KOTLINC_BIN" "${KT_SOURCES[@]}" \
    -cp "$ANDROID_JAR:$LIBS_CP:$WORK/classes" \
    -jvm-target 17 \
    -include-runtime \
    -d "$WORK/app.jar"

info "d8 ..."
# d8 vuole jar/zip/class, non directory: impacchetta R.class in un jar.
"$JAR_BIN" cf "$WORK/r.jar" -C "$WORK/classes" .
"$D8_BIN" --lib "$ANDROID_JAR" --min-api 26 --output "$WORK/dex" \
    "$WORK/app.jar" "$WORK/r.jar" "${LIBS_JARS[@]}"
ls "$WORK"/dex/classes*.dex >/dev/null 2>&1 || die "d8 non ha prodotto classes.dex"
# Guardia canale sul dex finale: marker atteso presente, altro assente.
# Cosi' una stable compilata come beta (bug 2.0.7) fallisce la build.
if [ "$MODE" = "release" ]; then EXPECTED_MARKER="krylo-channel:stable"; FORBIDDEN_MARKER="krylo-channel:beta";
else EXPECTED_MARKER="krylo-channel:beta"; FORBIDDEN_MARKER="krylo-channel:stable"; fi
grep -a -q "$EXPECTED_MARKER" "$WORK"/dex/classes*.dex \
    || die "dex senza marker canale atteso ($EXPECTED_MARKER): build rifiutata"
if grep -a -q "$FORBIDDEN_MARKER" "$WORK"/dex/classes*.dex; then
    die "dex con marker canale sbagliato ($FORBIDDEN_MARKER): build rifiutata"
fi
info "Guardia canale dex: $EXPECTED_MARKER presente, $FORBIDDEN_MARKER assente."

# Aggiungi i dex all'APK (jar tool del JDK, niente dipendenze extra).
(
    cd "$WORK/dex"
    # shellcheck disable=SC2035
    "$JAR_BIN" uf "$WORK/unsigned.apk" classes*.dex
)

info "zipalign ..."
"$ZIPALIGN_BIN" -f -p 4 "$WORK/unsigned.apk" "$WORK/aligned.apk"

# ---------- chiave e password (fuori repo, mai argv) ----------
if [ "$MODE" = "release" ]; then
    KEYSTORE="${KRYLO_KEYSTORE:-$APP_DIR/release-key/krylo-release.keystore}"
    PASS_FILE="${KRYLO_KEYSTORE_PASSWORD_FILE:-$APP_DIR/release-key/keystore-password.txt}"
    [ -f "$KEYSTORE" ] || die "keystore release non trovato: $KEYSTORE (override KRYLO_KEYSTORE)"
    [ -f "$PASS_FILE" ] || die "file password release non trovato: $PASS_FILE (override KRYLO_KEYSTORE_PASSWORD_FILE)"
else
    KEYSTORE="${KRYLO_KEYSTORE:-$APP_DIR/debug-key/debug.keystore}"
    PASS_FILE="${KRYLO_KEYSTORE_PASSWORD_FILE:-$APP_DIR/debug-key/password.txt}"
    mkdir -p "$(dirname "$KEYSTORE")"
    if [ ! -f "$PASS_FILE" ]; then
        # Password canary generata e salvata fuori repo, mai stampata.
        ( umask 077; head -c 32 /dev/urandom | od -An -tx1 | tr -d ' \n' > "$PASS_FILE" )
        chmod 600 "$PASS_FILE"
        info "Creato file password canary fuori repo: $PASS_FILE"
    fi
    if [ ! -f "$KEYSTORE" ]; then
        info "ATTENZIONE: creo una NUOVA chiave canary/debug in $KEYSTORE."
        info "Si installera' sopra una canary precedente solo se firmata con la stessa chiave."
        KRYLO_KS_PASS="$(head -n 1 "$PASS_FILE" | tr -d '\r\n')"
        export KRYLO_KS_PASS
        "$KEYTOOL_BIN" -genkeypair -keystore "$KEYSTORE" \
            -alias "${KRYLO_KEY_ALIAS:-krylo-canary}" \
            -keyalg RSA -keysize 2048 -validity 10000 \
            -dname "CN=Krylo Canary" \
            -storepass:env KRYLO_KS_PASS -keypass:env KRYLO_KS_PASS >/dev/null
        unset KRYLO_KS_PASS
    fi
fi

# Password: prima riga del file, solo in env, mai in argv/log.
KRYLO_KS_PASS="$(head -n 1 "$PASS_FILE" | tr -d '\r\n')"
[ -n "$KRYLO_KS_PASS" ] || die "file password vuoto: $PASS_FILE"
export KRYLO_KS_PASS
if [ -n "${KRYLO_KEY_PASSWORD_FILE:-}" ]; then
    [ -f "$KRYLO_KEY_PASSWORD_FILE" ] || die "file password chiave non trovato: $KRYLO_KEY_PASSWORD_FILE"
    KRYLO_KEY_PASS="$(head -n 1 "$KRYLO_KEY_PASSWORD_FILE" | tr -d '\r\n')"
else
    KRYLO_KEY_PASS="$KRYLO_KS_PASS"
fi
export KRYLO_KEY_PASS

ALIAS="${KRYLO_KEY_ALIAS:-}"
if [ -z "$ALIAS" ]; then
    ALIASES="$("$KEYTOOL_BIN" -list -v -keystore "$KEYSTORE" -storepass:env KRYLO_KS_PASS 2>/dev/null \
        | sed -n 's/^Alias name: //p' | tr -d '\r')"
    COUNT="$(printf '%s\n' "$ALIASES" | grep -c . || true)"
    if [ "$COUNT" -eq 1 ]; then
        ALIAS="$(printf '%s\n' "$ALIASES" | head -n 1)"
    else
        die "alias chiave non univoco in $KEYSTORE ($COUNT alias): imposta KRYLO_KEY_ALIAS."
    fi
fi
info "Firma con keystore fuori repo (alias: $ALIAS) ..."

"$APKSIGNER_BIN" sign \
    --ks "$KEYSTORE" \
    --ks-key-alias "$ALIAS" \
    --ks-pass env:KRYLO_KS_PASS \
    --key-pass env:KRYLO_KEY_PASS \
    --out "$WORK/signed.apk" \
    "$WORK/aligned.apk"
unset KRYLO_KS_PASS KRYLO_KEY_PASS

# ---------- verifiche finali ----------
info "Verifico firma, versione e permessi dell'APK ..."
VERIFY_OUT="$("$APKSIGNER_BIN" verify --verbose --print-certs "$WORK/signed.apk")" \
    || die "apksigner verify fallito"
CERT_SHA256="$(printf '%s\n' "$VERIFY_OUT" \
    | sed -n 's/.*certificate SHA-256 digest: //p' | head -n 1 | tr -d '[:space:]' | tr '[:upper:]' '[:lower:]')"
[ -n "$CERT_SHA256" ] || die "digest certificato non leggibile da apksigner verify"
info "Certificato firmatario SHA-256: $CERT_SHA256"

EXPECTED="${KRYLO_EXPECTED_CERT_SHA256:-}"
if [ -z "$EXPECTED" ]; then
    for candidate in \
        "$APP_DIR/expected-cert-sha256.txt" \
        "$(dirname "$KEYSTORE")/expected-cert-sha256.txt"; do
        if [ -f "$candidate" ]; then
            EXPECTED="$(head -n 1 "$candidate" | tr -d '[:space:]')"
            break
        fi
    done
fi
EXPECTED="$(printf '%s' "$EXPECTED" | tr '[:upper:]' '[:lower:]' | tr -d ':')"
CERT_NORM="$(printf '%s' "$CERT_SHA256" | tr -d ':')"
if [ -n "$EXPECTED" ]; then
    [ "$EXPECTED" = "$CERT_NORM" ] \
        || die "firma NON attesa: certificato $CERT_SHA256 != atteso configurato. APK non consegnato."
    info "Firma attesa: OK."
else
    info "ATTENZIONE: nessun digest atteso configurato (KRYLO_EXPECTED_CERT_SHA256 o expected-cert-sha256.txt): firma verificata ma non confrontata con un pin."
fi

BADGING="$("$AAPT2_BIN" dump badging "$WORK/signed.apk")"
printf '%s\n' "$BADGING" | grep -q "versionCode='$VC'" \
    || die "versionCode nell'APK diverso da $VC"
printf '%s\n' "$BADGING" | grep -q "versionName='$VN'" \
    || die "versionName nell'APK diverso da $VN"
PERMISSIONS="$("$AAPT2_BIN" dump permissions "$WORK/signed.apk" || true)"
if printf '%s\n' "$PERMISSIONS" | grep -q 'FOREGROUND_SERVICE'; then
    die "APK contiene FOREGROUND_SERVICE senza service: build rifiutata."
fi
if [ "$MODE" = "release" ]; then
    if printf '%s\n' "$PERMISSIONS" | grep -q 'android.permission.INTERNET'; then
        die "APK release contiene INTERNET: build rifiutata."
    fi
    info "Permessi release: nessuna INTERNET, nessun FOREGROUND_SERVICE."
else
    printf '%s\n' "$PERMISSIONS" | grep -q 'android.permission.INTERNET' \
        || die "APK canary senza INTERNET: update checker non funzionerebbe."
    info "Permessi canary: INTERNET presente, nessun FOREGROUND_SERVICE."
fi

# ---------- output ----------
# Nome APK sempre con versione (Stefano): Krylo-canary-1.6.54-vc215.apk,
# Krylo-beta-<versione>-vc<n>.apk, stable Krylo-<versione>-vc<n>.apk.
# Mai nomi generici o duplicati (1)/(2)/(3).
if [ "$MODE" = "canary" ]; then
    case "$VN_LOWER" in
        *beta*) OUT_APK="$OUT_DIR/Krylo-beta-${VN%-beta}-vc$VC.apk" ;;
        *) OUT_APK="$OUT_DIR/Krylo-canary-${VN%-canary}-vc$VC.apk" ;;
    esac
else
    OUT_APK="$OUT_DIR/Krylo-$VN-vc$VC.apk"
fi
cp "$WORK/signed.apk" "$OUT_APK"
APK_SHA256="$(sha256sum "$OUT_APK" | awk '{print $1}')"
printf '%s  %s\n' "$APK_SHA256" "$(basename "$OUT_APK")" > "$OUT_APK.sha256"

info "APK pronto: $OUT_APK"
info "SHA-256 APK: $APK_SHA256"
info "versionCode=$VC versionName=$VN modalita'=$MODE"
