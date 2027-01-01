#!/bin/bash
# Compila la aplicación de producción, la firma y la deja en Android/dist/.
#
#   Android/build-aux/build-apk.sh             compila y firma
#   Android/build-aux/build-apk.sh --install   y además lo instala en el dispositivo conectado (adb)
#   Android/build-aux/build-apk.sh --bundle    en vez del APK, el App Bundle (.aab) que se sube a Google Play
#
# La clave de firma está fuera del repositorio, en ~/claves/recetas-publicacion.jks o donde diga
# RECETAS_KEYSTORE. Si no existe, ofrece crearla. La contraseña se pide sin mostrarla, salvo que esté
# en RECETAS_KEYSTORE_PASSWORD.
set -euo pipefail

fail() { echo "error: $*" >&2; exit 1; }
step() { printf '\n== %s\n' "$*"; }
ask_password() {
    [ -t 0 ] || fail "falta RECETAS_KEYSTORE_PASSWORD y no hay terminal donde pedir la contraseña"
    read -rsp "$1: " password
    echo
}

install=false
bundle=false
for arg in "$@"; do
    case $arg in
        --install) install=true ;;
        --bundle) bundle=true ;;
        -h | --help) sed -n '2,10s/^# \{0,1\}//p' "$0"; exit 0 ;;
        *) fail "opción desconocida: $arg (ver --help)" ;;
    esac
done

if $install && $bundle; then fail "un App Bundle no se instala: usa --install sin --bundle"; fi

# Absoluta antes de cambiar de carpeta
keystore=$(realpath -m "${RECETAS_KEYSTORE:-$HOME/claves/recetas-publicacion.jks}")
key_alias=recetas
cd "$(dirname "$0")/.."

sdk=${ANDROID_HOME:-}
[ -n "$sdk" ] || sdk=$(sed -n 's/^sdk\.dir=//p' local.properties 2> /dev/null || true)
[ -d "$sdk/build-tools" ] || fail "no encuentro el SDK de Android: pon ANDROID_HOME, o sdk.dir en Android/local.properties"
apksigner=$(find "$sdk/build-tools" -maxdepth 2 -name apksigner | sort -V | tail -n 1)
[ -n "$apksigner" ] || fail "faltan las build-tools del SDK de Android"
for tool in keytool jarsigner; do command -v "$tool" > /dev/null || fail "falta el JDK 21 o posterior"; done

step "Clave de firma"
if [ ! -e "$keystore" ]; then
    echo "No existe $keystore."
    [ -t 0 ] || fail "hace falta una clave: lanza este guion en una terminal para crearla"
    read -rp "¿La creo ahora? [s/N] " answer
    [[ $answer == [sS]* ]] || fail "sin clave no se puede firmar, y Android no instala un APK sin firmar"
    ask_password "Contraseña nueva (6 caracteres como mínimo)"
    first=$password
    ask_password "Repítela"
    [ "$password" = "$first" ] || fail "no coinciden"
    [ "${#password}" -ge 6 ] || fail "es demasiado corta"
    export RECETAS_KEYSTORE_PASSWORD=$password
    (
        umask 077
        mkdir -p "$(dirname "$keystore")"
        keytool -genkeypair -keystore "$keystore" -storetype PKCS12 -storepass:env RECETAS_KEYSTORE_PASSWORD \
            -alias "$key_alias" -keyalg RSA -keysize 4096 -validity 10950 -dname "CN=Recetas"
    )
    echo "Creada. Guarda una copia del fichero y de la contraseña fuera de este equipo: sin ellos no se"
    echo "podrá actualizar la aplicación en los teléfonos que ya la tengan."
elif [ -z "${RECETAS_KEYSTORE_PASSWORD:-}" ]; then
    ask_password "Contraseña de $keystore"
    export RECETAS_KEYSTORE_PASSWORD=$password
fi
# Antes de compilar, para no enterarse al final
keytool -list -keystore "$keystore" -storepass:env RECETAS_KEYSTORE_PASSWORD -alias "$key_alias" > /dev/null 2>&1 \
    || fail "la contraseña no es esa o en $keystore no está la clave «$key_alias»"
echo "$keystore"

step "Compilación"
# Sin la contraseña en su entorno: Gradle no la necesita
env -u RECETAS_KEYSTORE_PASSWORD ./gradlew --console=plain "$($bundle && echo bundleRelease || echo assembleRelease)"

step "Firma"
version=$(sed -n 's/^ *versionName = "\(.*\)"$/\1/p' app/build.gradle.kts)
code=$(sed -n 's/^ *versionCode = \([0-9]*\)$/\1/p' app/build.gradle.kts)
[ -n "$version" ] && [ -n "$code" ] || fail "no encuentro la versión en app/build.gradle.kts"
mkdir -p dist
if $bundle; then
    # apksigner no firma un App Bundle. Esta firma dice a Play quién lo sube; la que llega a los teléfonos la pone Play
    result=dist/recetas-$version.aab
    jarsigner -keystore "$keystore" -storepass:env RECETAS_KEYSTORE_PASSWORD -sigalg SHA256withRSA -digestalg SHA-256 \
        -signedjar "$result" app/build/outputs/bundle/release/app-release.aab "$key_alias" > /dev/null
    # Sin firmar no da error, así que hay que leer lo que dice. En inglés: en español, keytool falla
    verdict=$(jarsigner -J-Duser.language=en -verify "$result")
    [[ $verdict == *"jar verified"* ]] || fail "la firma de $result no es válida"
    keytool -J-Duser.language=en -printcert -jarfile "$result" | sed -n 's/^.*SHA256: /Certificado SHA-256: /p' | sort -u
else
    result=dist/recetas-$version.apk
fi
# Con ese permiso, Java no llena la pantalla de avisos sobre apksigner
quiet=-J-enable-native-access=ALL-UNNAMED
$bundle || "$apksigner" "$quiet" sign --ks "$keystore" --ks-key-alias "$key_alias" --ks-pass env:RECETAS_KEYSTORE_PASSWORD \
    --v4-signing-enabled false --out "$result" app/build/outputs/apk/release/app-release-unsigned.apk
$bundle || "$apksigner" "$quiet" verify --print-certs "$result" | sed -n 's/.*certificate SHA-256 digest: /Certificado SHA-256: /p'
# Para leer los errores de esta versión: R8 cambia los nombres
cp app/build/outputs/mapping/release/mapping.txt "dist/recetas-$version-mapping.txt"

commit=$(git rev-parse --short HEAD)
[ -z "$(git status --porcelain -- .)" ] || commit="$commit y cambios sin confirmar"
echo "Versión $version ($code), de $commit"
echo "$PWD/$result ($(du -h "$result" | cut -f1))"

if $install; then
    step "Instalación"
    "$sdk/platform-tools/adb" install -r "$result"
fi
