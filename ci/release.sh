#!/usr/bin/env bash
set -euo pipefail
[[ "$GITHUB_REF" == refs/heads/main ]]
tag="v8.0.${GITHUB_RUN_NUMBER}.${GITHUB_RUN_ATTEMPT}"
apk=Hermes-Bridge.apk
repo="repos/$GITHUB_REPOSITORY"
[[ "$(gh api "$repo/commits/main" --jq .sha)" == "$GITHUB_SHA" ]] || { echo "Superseded build"; exit 0; }
[[ -s SIGNER.sha256 ]]
notes="Hermes Personal 9.0. Install over your current Personal APK. The v8.0 tag keeps existing updaters compatible. Try Home → Live & tasks for floating voice and text commands, screen highlights, queued tasks, navigation lessons, local speech, model diagnostics and daily summaries. Access depends on the app and device. Test providers only when ready to use credits. Native call audio restrictions still apply."
gh release create "$tag" --target "$GITHUB_SHA" --title "Hermes Bridge 9.0 · Live · $tag" \
  --notes "$notes" --latest "$apk" "$apk.sha256"
dir="$(mktemp -d)"
for i in 1 2 3; do
  if gh release download "$tag" --clobber -D "$dir" -p "$apk" -p "$apk.sha256"; then break; fi
  sleep 5
done
cmp "$apk.sha256" "$dir/$apk.sha256"
(cd "$dir" && sha256sum -c "$apk.sha256")
[[ "$(gh api "$repo/releases/latest" --jq .tag_name)" == "$tag" ]]
echo "Verified https://github.com/$GITHUB_REPOSITORY/releases/download/$tag/$apk"
# Only prune complete, older APK releases managed by this workflow.
gh api --paginate "$repo/releases?per_page=100" --jq '.[] | select(.draft==false and (.tag_name | test("^v(7[.][01]-preview|8[.]0)[.][0-9]+[.][0-9]+$")) and (.name | startswith("Hermes Bridge ")) and (.assets | any(.name | endswith(".apk"))) and (.assets | all(.name | test("^Hermes-Bridge(-.*)?[.]apk([.]sha256)?$")))) | .tag_name' > "$dir/previous"
while IFS= read -r old; do
  [[ -z "$old" || "$old" == "$tag" ]] && continue
  [[ "$(gh api "$repo/releases/latest" --jq .tag_name)" == "$tag" ]] || exit 1
  gh release delete "$old" --cleanup-tag --yes
done < "$dir/previous"
echo "Remaining release tags"
gh api --paginate "$repo/releases?per_page=100" --jq '.[].tag_name'
