#!/usr/bin/env bash
# Run locally, never in the public repository or in an untrusted runner.
set -euo pipefail
umask 077
repo=enaclee/enaverse-pc
dir="$HOME/.enaverse-signing"
mkdir -p "$dir"
key="$dir/enaverse.p12"
command -v keytool >/dev/null
command -v gh >/dev/null
gh auth status
if [[ ! -f "$key" ]]; then
  keytool -genkeypair -storetype PKCS12 -keystore "$key" -alias enaverse \
    -keyalg RSA -keysize 3072 -validity 10000 -dname "CN=ENAVERSE"
fi
read -r -s -p "Existing keystore password: " password; echo
export ENA_LOCAL_PASSWORD="$password"
cert="$(keytool -exportcert -alias enaverse -keystore "$key" -storepass:env ENA_LOCAL_PASSWORD | openssl dgst -sha256 | awk '{print $NF}')"
[[ "$cert" =~ ^[a-f0-9]{64}$ ]]
printf 'Certificate SHA-256: %s\n' "$cert"
read -r -p "Configure GitHub Secrets for $repo? (yes/no): " confirm
[[ "$confirm" == yes ]] || exit 1
base64 < "$key" | tr -d '\r\n' | gh secret set ENA_KEYSTORE_B64 --repo "$repo"
printf '%s' "$password" | gh secret set ENA_STORE_PASSWORD --repo "$repo"
printf '%s' "$cert" | gh secret set ENA_SIGNING_CERT_SHA256 --repo "$repo"
unset ENA_LOCAL_PASSWORD password
echo "Keep an encrypted offline copy of $key and its password. Do not commit the key."
echo "Run Android workflow from branch android-v7."
