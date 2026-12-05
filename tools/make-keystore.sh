#!/usr/bin/env bash
# One-time signing key setup. Works in Termux and in Debian/Ubuntu terminals.
# The key is created on your device and sent straight into GitHub Actions secrets.
# Nothing is printed and nothing is uploaded as a file.
set -euo pipefail
umask 077

REPO="${1:-mad1mystic/LightBoard}"
DIR="$HOME/.lightboard-signing"

install_pkgs() {
  if command -v pkg >/dev/null 2>&1 && [ -n "${TERMUX_VERSION:-}" ]; then
    pkg install -y "$@"
  elif command -v apt-get >/dev/null 2>&1; then
    local SUDO=""
    [ "$(id -u)" -eq 0 ] || SUDO="sudo"
    $SUDO apt-get update -qq
    $SUDO apt-get install -y "$@"
  else
    echo "Install these yourself, then run again: $*"; exit 1
  fi
}

if [ -n "${TERMUX_VERSION:-}" ]; then JAVA_PKG=openjdk-17; else JAVA_PKG=default-jre-headless; fi
command -v keytool >/dev/null 2>&1 || install_pkgs "$JAVA_PKG"
command -v gh >/dev/null 2>&1 || install_pkgs gh
gh auth status >/dev/null 2>&1 || gh auth login

if [ -e "$DIR/release.jks" ]; then
  echo "A key already exists in $DIR. Not overwriting it."
  exit 1
fi
mkdir -p "$DIR"; chmod 700 "$DIR"

PW="$(head -c 64 /dev/urandom | base64 | tr -dc 'A-Za-z0-9' | cut -c1-28)"
keytool -genkeypair -noprompt \
  -keystore "$DIR/release.jks" -storetype PKCS12 \
  -alias lightboard -keyalg RSA -keysize 4096 -validity 10000 \
  -storepass "$PW" -keypass "$PW" \
  -dname "CN=LightBoard, OU=Android, O=mad1mystic" >/dev/null

base64 -w0 "$DIR/release.jks" | gh secret set KEYSTORE_BASE64 -R "$REPO"
printf '%s' "$PW"      | gh secret set KEYSTORE_PASSWORD -R "$REPO"
printf '%s' "$PW"      | gh secret set KEY_PASSWORD -R "$REPO"
printf '%s' lightboard | gh secret set KEY_ALIAS -R "$REPO"
printf '%s' "$PW" > "$DIR/password.txt"

echo "Done. Four secrets saved to $REPO."
echo "Back up $DIR somewhere private. It holds the key and its password."
echo "Losing it means future APKs cannot update an installed copy."
