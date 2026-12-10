#!/bin/bash
# One-time setup: a permanent signing key for the Stock Market app, so every new GitHub release
# installs over the existing app (Android only allows an update signed with the same key).
#
#   1. Makes a keystore in ~/.stockmarket-signing (outside the repo; never commit it).
#   2. Stores it in the GitHub repository's Actions secrets, where the build workflow uses it.
#   3. Starts a new build, so a release signed with the permanent key appears in a few minutes.
#
# Run it again any time: it reuses the existing key and only re-uploads the secrets.
# BACK UP ~/.stockmarket-signing (e.g. to a password manager). If the key is lost, the next build
# can't update the installed app and you'd have to uninstall and reinstall once.
set -euo pipefail

REPO="saketdix-app/stock-tracker-mobile"
DIR="$HOME/.stockmarket-signing"
KS="$DIR/release.jks"
PW="$DIR/password.txt"
ALIAS="stockmarket"

KEYTOOL="$(command -v keytool || true)"
[ -z "$KEYTOOL" ] && KEYTOOL="/Applications/Android Studio.app/Contents/jbr/Contents/Home/bin/keytool"
command -v gh >/dev/null || { echo "Install the GitHub CLI (gh) and run 'gh auth login' first."; exit 1; }

mkdir -p "$DIR" && chmod 700 "$DIR"
if [ ! -f "$KS" ]; then
  echo "Making a new signing key in $DIR"
  PASS="$(openssl rand -base64 32 | tr -dc 'A-Za-z0-9' | head -c 32)"
  ( umask 077; printf '%s' "$PASS" > "$PW" )
  "$KEYTOOL" -genkeypair -keystore "$KS" -storetype PKCS12 -alias "$ALIAS" -keyalg RSA -keysize 4096 \
    -validity 10000 -storepass "$PASS" -keypass "$PASS" -dname "CN=Stock Market, O=Stock Market" >/dev/null
  chmod 600 "$KS"
else
  echo "Using the existing key in $DIR"
fi

echo "Saving the key as GitHub Actions secrets in $REPO"
base64 < "$KS" | tr -d '\n' | gh secret set ANDROID_KEYSTORE_B64 -R "$REPO"
gh secret set ANDROID_KEYSTORE_PASSWORD -R "$REPO" < "$PW"
printf '%s' "$ALIAS" | gh secret set ANDROID_KEY_ALIAS -R "$REPO"

echo "Starting a new build"
gh workflow run android.yml -R "$REPO" --ref main
echo
echo "Done. In about 5 minutes a new release appears at https://github.com/$REPO/releases/latest"
echo "Install it once over a fresh install (uninstall the old app first, one last time)."
echo "After that, every update installs over the app: Settings > App updates > Check for updates."
echo "Back up $DIR somewhere safe."
