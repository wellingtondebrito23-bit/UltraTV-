#!/usr/bin/env bash
# Execute apenas em um computador confiável, fora de qualquer repositório.
set -euo pipefail
umask 077
if [[ $# -ne 3 ]]; then
  echo "Uso: bash sign-release.sh APK_SEM_ASSINATURA CAMINHO_PRIVADO_DA_CHAVE.p12 APK_FINAL" >&2
  exit 2
fi
input=$1; key=$2; output=$3
[[ -f "$input" ]] || { echo "APK de entrada não encontrado." >&2; exit 2; }
[[ ! -e "$output" && ! -L "$output" ]] || { echo "O APK de saída já existe. Não será sobrescrito." >&2; exit 2; }
[[ -d "$(dirname "$key")" && -d "$(dirname "$output")" ]] || { echo "Crie previamente as pastas privadas de chave e saída." >&2; exit 2; }
[[ "$input" != "$output" && "$input" != "$key" && "$key" != "$output" ]] || exit 2
sdk=${ANDROID_SDK_ROOT:-${ANDROID_HOME:-}}
bt=""
if [[ -n "$sdk" && -x "$sdk/build-tools/35.0.0/apksigner" ]]; then bt="$sdk/build-tools/35.0.0/"; fi
command -v "${bt}apksigner" >/dev/null && command -v "${bt}zipalign" >/dev/null && command -v keytool >/dev/null || { echo "Instale JDK 17 e Android SDK Build-Tools 35.0.0." >&2; exit 2; }
if "${bt}apksigner" verify "$input" >/dev/null 2>&1; then echo "A entrada já está assinada; recusei substituição de assinatura." >&2; exit 2; fi
if [[ ! -e "$key" ]]; then
  [[ ! -L "$key" ]] || exit 2
  echo "Uma nova chave de distribuição será criada neste local privado: $key"
  echo "Guarde a chave e a senha em backups seguros separados; perdê-las impede atualizações."
  read -r -p "Digite CRIAR para confirmar: " confirm
  [[ "$confirm" == CRIAR ]] || exit 1
  # O keytool solicita a senha em interação local; nenhum argumento contém a senha.
  keytool -genkeypair -keystore "$key" -storetype PKCS12 -alias ultracine -keyalg RSA -keysize 4096 -validity 10000 -dname "CN=UltraCine, O=UltraCine"
fi
[[ -f "$key" && ! -L "$key" ]] || { echo "Chave inválida." >&2; exit 2; }
tmp=$(mktemp -d)
trap 'rm -rf "$tmp"' EXIT
"${bt}zipalign" -f 4 "$input" "$tmp/aligned.apk"
# O apksigner solicita a senha localmente. Nunca forneça a senha em texto no chat.
"${bt}apksigner" sign --ks "$key" --ks-key-alias ultracine --out "$tmp/signed.apk" "$tmp/aligned.apk"
"${bt}apksigner" verify --verbose --print-certs "$tmp/signed.apk"
"${bt}zipalign" -c 4 "$tmp/signed.apk"
[[ ! -e "$output" && ! -L "$output" ]] || exit 2
mv -n "$tmp/signed.apk" "$output"
[[ -f "$output" && ! -e "$tmp/signed.apk" ]] || { echo "Falha em gravar o APK final." >&2; exit 1; }
echo "APK assinado e verificado: $output"
echo "Guarde privadamente a chave existente; reutilize a MESMA chave nas próximas versões."
