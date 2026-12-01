#!/usr/bin/env bash
# Builds a released version's iPhone app on this Mac and sends it to TestFlight,
# as the release workflow's ios job does, only faster. Then it attaches
# kimono-ios.json to the GitHub release, so the Portal offers it and the
# workflow, seeing it there, doesn't send a second build.
#
#   apps/compose/scripts/testflight.sh            # the newest v* tag
#   apps/compose/scripts/testflight.sh v0.40.0
#   apps/compose/scripts/testflight.sh --archive-only v0.40.0   # build, send nothing
#
# Builds the tag itself (in a temporary worktree), whatever is checked out.
# Reads ~/.config/kimono/ios-release.env:
#   ASC_KEY_ID=…  ASC_ISSUER_ID=…  APPLE_TEAM_ID=…
# with the key at ~/.config/kimono/AuthKey_<ASC_KEY_ID>.p8, and signs with
# ~/.config/kimono/ios-signing.p12 (password in ios-signing.password), the
# same certificate CI uses, so Xcode never makes a new one.
set -euo pipefail

CONFIG="$HOME/.config/kimono"
REPO="${KIMONO_REPOSITORY:-kimonoapps/kimono}"
ROOT="$(git -C "$(dirname "$0")" rev-parse --show-toplevel)"

[ -f "$CONFIG/ios-release.env" ] || { echo "Missing $CONFIG/ios-release.env (ASC_KEY_ID, ASC_ISSUER_ID, APPLE_TEAM_ID)." >&2; exit 1; }
# shellcheck disable=SC1091
. "$CONFIG/ios-release.env"
: "${ASC_KEY_ID:?}" "${ASC_ISSUER_ID:?}" "${APPLE_TEAM_ID:?}"
KEY="$CONFIG/AuthKey_$ASC_KEY_ID.p8"
for f in "$KEY" "$CONFIG/ios-signing.p12" "$CONFIG/ios-signing.password"; do
  [ -f "$f" ] || { echo "Missing $f." >&2; exit 1; }
done
for tool in xcodebuild xcodegen gh; do
  command -v "$tool" >/dev/null || { echo "Needs $tool." >&2; exit 1; }
done
export JAVA_HOME="${JAVA_HOME:-/opt/homebrew/opt/openjdk@21}"

ARCHIVE_ONLY=false
if [ "${1:-}" = --archive-only ]; then ARCHIVE_ONLY=true; shift; fi

git -C "$ROOT" fetch -q --tags origin
TAG="${1:-$(git -C "$ROOT" tag --list 'v[0-9]*' --sort=-v:refname | head -1)}"
git -C "$ROOT" rev-parse -q --verify "refs/tags/$TAG" >/dev/null || { echo "No tag $TAG." >&2; exit 1; }
VERSION="${TAG#v}"
IFS=. read -r MAJOR MINOR PATCH <<< "$VERSION"
BUILD=$(( MAJOR * 1000000 + MINOR * 1000 + PATCH ))

gh release view "$TAG" --repo "$REPO" >/dev/null 2>&1 || { echo "There's no GitHub release $TAG yet; wait for the workflow's release job." >&2; exit 1; }
if ! $ARCHIVE_ONLY && gh release view "$TAG" --repo "$REPO" --json assets -q '.assets[].name' | grep -qx kimono-ios.json; then
  echo "$TAG already has an iPhone build on TestFlight (kimono-ios.json is attached)."
  exit 0
fi

WORK="$(mktemp -d "${TMPDIR:-/tmp}/kimono-testflight.XXXXXX")"
KEYCHAIN="$WORK/signing.keychain-db"
KEYCHAINS_BEFORE="$(security list-keychains -d user | tr -d '"' | xargs)"
cleanup() {
  # shellcheck disable=SC2086
  security list-keychains -d user -s $KEYCHAINS_BEFORE
  security delete-keychain "$KEYCHAIN" 2>/dev/null || true
  git -C "$ROOT" worktree remove --force "$WORK/src" 2>/dev/null || true
  rm -rf "$WORK"
}
trap cleanup EXIT

echo "Building Kimono $VERSION ($BUILD) from $TAG…"
git -C "$ROOT" worktree add -q --detach "$WORK/src" "$TAG"

# CI's certificate, in a keychain of its own for this build only.
KEYCHAIN_PASSWORD="$(openssl rand -hex 16)"
security create-keychain -p "$KEYCHAIN_PASSWORD" "$KEYCHAIN"
security set-keychain-settings -lut 21600 "$KEYCHAIN"
security unlock-keychain -p "$KEYCHAIN_PASSWORD" "$KEYCHAIN"
security import "$CONFIG/ios-signing.p12" -k "$KEYCHAIN" -f pkcs12 -P "$(cat "$CONFIG/ios-signing.password")" -T /usr/bin/codesign -T /usr/bin/security >/dev/null
security set-key-partition-list -S apple-tool:,apple: -s -k "$KEYCHAIN_PASSWORD" "$KEYCHAIN" >/dev/null
# shellcheck disable=SC2086
security list-keychains -d user -s "$KEYCHAIN" $KEYCHAINS_BEFORE

cd "$WORK/src/apps/compose/iosApp"
xcodegen -q
AUTH=(-allowProvisioningUpdates -authenticationKeyPath "$KEY" -authenticationKeyID "$ASC_KEY_ID" -authenticationKeyIssuerID "$ASC_ISSUER_ID")
START=$SECONDS
xcodebuild -quiet -project Kimono.xcodeproj -scheme Kimono -configuration Release \
  -destination 'generic/platform=iOS' -archivePath "$WORK/Kimono.xcarchive" archive "${AUTH[@]}" \
  DEVELOPMENT_TEAM="$APPLE_TEAM_ID" CODE_SIGN_STYLE=Automatic \
  MARKETING_VERSION="$VERSION" CURRENT_PROJECT_VERSION="$BUILD"
echo "Archived in $(( (SECONDS - START) / 60 )) min."
if $ARCHIVE_ONLY; then echo "Archive only: nothing sent."; exit 0; fi

# The workflow may have finished first; TestFlight won't take the same build twice.
if gh release view "$TAG" --repo "$REPO" --json assets -q '.assets[].name' | grep -qx kimono-ios.json; then
  echo "The workflow sent $TAG's iPhone build first; not sending this one."
  exit 0
fi

cat > "$WORK/export.plist" <<PLIST
<?xml version="1.0" encoding="UTF-8"?>
<!DOCTYPE plist PUBLIC "-//Apple//DTD PLIST 1.0//EN" "http://www.apple.com/DTDs/PropertyList-1.0.dtd">
<plist version="1.0"><dict>
  <key>method</key><string>app-store-connect</string>
  <key>destination</key><string>upload</string>
  <key>teamID</key><string>$APPLE_TEAM_ID</string>
  <key>signingStyle</key><string>automatic</string>
  <key>manageAppVersionAndBuildNumber</key><false/>
</dict></plist>
PLIST
xcodebuild -quiet -exportArchive -archivePath "$WORK/Kimono.xcarchive" \
  -exportOptionsPlist "$WORK/export.plist" -exportPath "$WORK/export" "${AUTH[@]}"

printf '{"version":"%s","build":%s}\n' "$VERSION" "$BUILD" > "$WORK/kimono-ios.json"
gh release upload "$TAG" --repo "$REPO" --clobber "$WORK/kimono-ios.json"
echo "Kimono $VERSION ($BUILD) is on its way to TestFlight, in $(( (SECONDS - START) / 60 )) min."
