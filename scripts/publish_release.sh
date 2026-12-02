#!/usr/bin/env bash
set -euo pipefail
SCRIPT_DIR="$(cd "$(dirname "${BASH_SOURCE[0]}")" && pwd)"
: "${GH_TOKEN:?No GitHub token}"
: "${GITHUB_REPOSITORY:?No repository}"
: "${EXPECTED_APPS_JSON:?Missing plan}"
: "${EXPECTED_TARGETS_JSON:?Missing app versions}"
: "${EXPECTED_PATCHES_TAG:?Missing patches tag}"
: "${EXPECTED_RELEASE_TAG:?Missing release tag}"
: "${RELEASE_MODE:?Missing mode}"

[[ "$RELEASE_MODE" == "new_release" || "$RELEASE_MODE" == "update_existing" ]] ||
  { echo "Invalid mode" >&2; exit 2; }
tag="morphe-${EXPECTED_PATCHES_TAG#v}"
[[ "$tag" == "$EXPECTED_RELEASE_TAG" ]] || { echo "Tag mismatch" >&2; exit 2; }
mapfile -t infos < <(find artifacts -type f -name build-info.env | sort)
num="$(jq -er 'length' <<< "$EXPECTED_APPS_JSON")"
(( num > 0 && ${#infos[@]} <= num )) ||
  { echo "Unexpected number of build artifacts: ${#infos[@]} (planned $num)" >&2; exit 3; }
if (( ${#infos[@]} == 0 )); then
  echo "No verified APK artifact to publish. Failed apps will be retried on the next check."
  # A failed forced rebuild must not demote an already complete release.
  echo "::error::Build was planned but produced no verified APKs."
  exit 1
fi
read_value() { sed -n "s/^${1}=//p" "$2" | head -n 1; }
declare -A seen=()
apks=()
for info in "${infos[@]}"; do
  app="$(read_value APP_KEY "$info")"
  version="$(read_value APP_VERSION "$info")"
  patches="$(read_value MORPHE_PATCHES_TAG "$info")"
  case "$app" in youtube|youtube-music) ;; *) echo "Unexpected app $app" >&2; exit 3 ;; esac
  jq -e --arg app "$app" 'index($app) != null' <<< "$EXPECTED_APPS_JSON" >/dev/null ||
    { echo "App $app was not planned" >&2; exit 3; }
  wanted="$(jq -er --arg app "$app" '.[$app]' <<< "$EXPECTED_TARGETS_JSON")"
  [[ "$version" == "$wanted" && "$patches" == "$EXPECTED_PATCHES_TAG" ]] ||
    { echo "Unexpected app/patch version for $app" >&2; exit 3; }
  [[ -z "${seen[$app]:-}" ]] || { echo "Duplicate $app" >&2; exit 3; }
  seen[$app]=1
  apk="$(dirname "$info")/$(read_value OUTPUT_APK "$info")"
  [[ -s "$apk" ]] || { echo "Missing APK $apk" >&2; exit 3; }
  checksum="$(read_value APK_SHA256 "$info")"
  echo "$checksum  $apk" | sha256sum -c - >/dev/null ||
    { echo "APK hash mismatch $apk" >&2; exit 3; }
  apks+=("$apk")
done
for app in $(jq -r '.[]' <<< "$EXPECTED_APPS_JSON"); do
  [[ -n "${seen[$app]:-}" ]] ||
    echo "::warning::Planned app $app did not produce an APK; will retry on the next check."
done

previous="$(mktemp)"
trap 'rm -f "$previous"' EXIT
if [[ "$RELEASE_MODE" == update_existing ]]; then
  gh api "repos/$GITHUB_REPOSITORY/releases/tags/$tag" > "$previous"
else
  echo '{}' > "$previous"
fi
if [[ "$RELEASE_MODE" == "new_release" ]]; then
  if gh release view "$tag" --repo "$GITHUB_REPOSITORY" >/dev/null 2>&1; then
    echo "Release already exists - refuse to overwrite" >&2
    exit 3
  fi
  gh release create "$tag" "${apks[@]}" \
    --repo "$GITHUB_REPOSITORY" --target main --prerelease --latest=false \
    --title "Youtobe Patched $EXPECTED_PATCHES_TAG" \
    --notes "Youtobe Patched Stable APKs. Upstream Morphe $EXPECTED_PATCHES_TAG. Missing apps will be added on a future check."
else
  gh release view "$tag" --repo "$GITHUB_REPOSITORY" >/dev/null
  for info in "${infos[@]}"; do
    app="$(read_value APP_KEY "$info")"
    apk="$(dirname "$info")/$(read_value OUTPUT_APK "$info")"
    keep="$(basename "$apk")"
    gh release upload "$tag" "$apk" --repo "$GITHUB_REPOSITORY" --clobber
    mapfile -t names < <(gh release view "$tag" --repo "$GITHUB_REPOSITORY" \
      --json assets --jq '.assets[].name')
    for old in "${names[@]}"; do
      [[ "$old" != "$keep" ]] || continue
      # Never delete the other app's assets when updating only one app.
      case "$app:$old" in
        youtube:YouTube-Music-*.apk|youtube:Youtobe-Patched-YouTube-Music-*.apk|youtube:YoutubeMusic-*.apk) continue ;;
        youtube:YouTube-*.apk|youtube:Youtobe-Patched-YouTube-*.apk|youtube:Youtube-*.apk|youtube-music:YouTube-Music-*.apk|youtube-music:Youtobe-Patched-YouTube-Music-*.apk|youtube-music:YoutubeMusic-*.apk) ;;
        *) continue ;;
      esac
      gh release delete-asset "$tag" "$old" --repo "$GITHUB_REPOSITORY" --yes
    done
  done
fi

notes="$(mktemp)"
{
  echo "# Youtobe Patched"
  echo
  echo "- Upstream patch engine: **Morphe $EXPECTED_PATCHES_TAG**"
  echo "- Publication policy: **Latest only after both verified Stable APKs are available**"
  echo
  echo "## YouTube"
  youtube_assets="$(gh release view "$tag" --repo "$GITHUB_REPOSITORY" --json assets --jq '.assets[].name' | grep -E '^YouTube-[0-9]' || true)"
  if [[ -n "$youtube_assets" ]]; then
    printf '%s\n' "$youtube_assets" | sort | sed 's/^/- /'
  else
    echo "- No verified APK published yet; the next Stable check will retry this app."
  fi
  echo
  echo "## YouTube Music"
  music_assets="$(gh release view "$tag" --repo "$GITHUB_REPOSITORY" --json assets --jq '.assets[].name' | grep -E '^YouTube-Music-[0-9]' || true)"
  if [[ -n "$music_assets" ]]; then
    printf '%s\n' "$music_assets" | sort | sed 's/^/- /'
  else
    echo "- No verified APK published yet; the next Stable check will retry this app."
  fi
} > "$notes"
release_json="$(mktemp)"
gh api "repos/$GITHUB_REPOSITORY/releases/tags/$tag" > "$release_json"
python3 "$SCRIPT_DIR/release_revisions.py" "$previous" "$release_json" "${infos[@]}" >> "$notes"
if python3 - "$release_json" "$EXPECTED_TARGETS_JSON" "$EXPECTED_PATCHES_TAG" "$SCRIPT_DIR" <<'PY'
import json, sys
sys.path.insert(0, sys.argv[4])
from asset_naming import current_asset
assets = json.load(open(sys.argv[1]))["assets"]
targets = json.loads(sys.argv[2])
patch = sys.argv[3].removeprefix("v")
sys.exit(0 if all(any(current_asset(a["name"], app, ver, patch) for a in assets)
                  for app, ver in targets.items()) else 1)
PY
then
  flags=(--prerelease=false --latest)
else
  flags=(--prerelease --latest=false)
fi
gh release edit "$tag" --repo "$GITHUB_REPOSITORY" "${flags[@]}" \
  --title "Youtobe Patched $EXPECTED_PATCHES_TAG" --notes-file "$notes"
while IFS= read -r id; do
  gh api --method PATCH "repos/$GITHUB_REPOSITORY/releases/assets/$id" -f label="" >/dev/null
done < <(jq -r '.assets[] | select((.name | endswith(".apk")) and ((.label // "") | startswith("build:"))) | .id' "$release_json")
rm -f "$notes" "$release_json"
echo "Published ${#apks[@]} Youtobe Patched APK(s) to $tag; mode=$RELEASE_MODE"
{
 echo "## Youtobe Patched — Published"
 echo "- Release: https://github.com/$GITHUB_REPOSITORY/releases/tag/$tag"
 echo "- Mode: $RELEASE_MODE"
 echo "- APKs: ${#apks[@]}"
} >> "$GITHUB_STEP_SUMMARY"
