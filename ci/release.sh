#!/usr/bin/env bash
set -euo pipefail
[[ "$GITHUB_REF" == refs/heads/main ]]
tag="v8.0.${GITHUB_RUN_NUMBER}.${GITHUB_RUN_ATTEMPT}"
apk=Hermes-Bridge.apk
repo="repos/$GITHUB_REPOSITORY"
[[ "$(gh api "$repo/commits/main" --jq .sha)" == "$GITHUB_SHA" ]] || { echo "Superseded build"; exit 0; }
[[ -s SIGNER.sha256 ]]
version="9.3.$GITHUB_RUN_NUMBER.$GITHUB_RUN_ATTEMPT"
# Compatibility tags are read by existing Personal clients. Never promote a downgrade.
newer() {
  local old="$1"
  [[ "$old" =~ ^v8\.0\.([0-9]{1,6})\.([0-9]{1,2})$ ]] || return 1
  (( GITHUB_RUN_NUMBER*100+GITHUB_RUN_ATTEMPT > 10#${BASH_REMATCH[1]}*100+10#${BASH_REMATCH[2]} ))
}
latest="$(gh api "$repo/releases" --jq '[.[] | select(.draft == false and .prerelease == false)][0].tag_name // ""')"
if [[ "$latest" == v8.0.* ]] && ! newer "$latest"; then
  echo "Refusing to replace equal or newer release $latest"
  exit 1
fi
dir="$(mktemp -d)"
trap 'rm -rf "$dir"' EXIT
notes="Hermes Personal $version · Android 8+

Install this APK over Hermes Personal. Keep the installed app and confirm Update in Android. The v8.0 tag keeps older updaters working.

- Voice playback uses Android speech by default. Online voice is opt-in.
- Clearer access prompts, narrower permissions and safer provider settings.
- Relay uses a private connection. Reconnect from Settings after restarting your phone.
- Update the relay and the phone together. Cancelling a pending relay command now dismisses its review. Check the phone before retrying an action that may already have started.
- Includes Android 16 compatibility and a tested Android 13 upgrade path.

SHA-256  $(cut -d' ' -f1 "$apk.sha256")"
sha256sum -c "$apk.sha256"
gh release create "$tag" --draft --target "$GITHUB_SHA" --title "Hermes Bridge $version · Personal" \
  --notes "$notes" "$apk" "$apk.sha256"
draft="$(gh api "$repo/releases" --jq ".[] | select(.draft == true and .tag_name == \"$tag\" and .target_commitish == \"$GITHUB_SHA\") | .id")"
[[ "$draft" =~ ^[0-9]+$ ]]
gh api "$repo/releases/$draft/assets" > "$dir/assets.json"
for asset in "$apk" "$apk.sha256"; do
  id="$(jq -r --arg name "$asset" '.[] | select(.name==$name and .state=="uploaded") | .id' "$dir/assets.json")"
  [[ "$id" =~ ^[0-9]+$ ]]
  for delay in 2 5 10; do
    if gh api -H 'Accept: application/octet-stream' "$repo/releases/assets/$id" > "$dir/$asset" && cmp -s "$asset" "$dir/$asset"; then break; fi
    sleep "$delay"
  done
  cmp "$asset" "$dir/$asset"
done
(cd "$dir" && sha256sum -c "$apk.sha256")
[[ "$(gh api "$repo/commits/main" --jq .sha)" == "$GITHUB_SHA" ]]
gh api -X PATCH "$repo/releases/$draft" -F draft=false -f make_latest=true --silent
for delay in 1 3 5 10; do
  if [[ "$(gh api "$repo/releases/latest" --jq .tag_name)" == "$tag" ]]; then break; fi
  sleep "$delay"
done
[[ "$(gh api "$repo/releases/latest" --jq .tag_name)" == "$tag" ]]
echo "Verified https://github.com/$GITHUB_REPOSITORY/releases/download/$tag/$apk"
# Only prune complete, older APK releases managed by this workflow.
gh api --paginate "$repo/releases?per_page=100" --jq '.[] | select(.draft==false and (.tag_name | test("^v(7[.][01]-preview|8[.]0)[.][0-9]+[.][0-9]+$")) and (.name | startswith("Hermes Bridge ")) and (.assets | any(.name | endswith(".apk"))) and (.assets | all(.name | test("^Hermes-Bridge(-.*)?[.]apk([.]sha256)?$")))) | .tag_name' > "$dir/previous"
while IFS= read -r old; do
  [[ -z "$old" || "$old" == "$tag" ]] && continue
  if [[ "$old" == v8.0.* ]] && ! newer "$old"; then continue; fi
  [[ "$(gh api "$repo/releases/latest" --jq .tag_name)" == "$tag" ]] || exit 1
  gh release delete "$old" --cleanup-tag --yes
done < "$dir/previous"
echo "Remaining release tags"
gh api --paginate "$repo/releases?per_page=100" --jq '.[].tag_name'
