#!/usr/bin/env bash
set -euo pipefail
[[ "$GITHUB_REF" == refs/heads/main ]]
tag="v7.1-preview.${GITHUB_RUN_NUMBER}.${GITHUB_RUN_ATTEMPT}"
apk=Hermes-Bridge-7.1-preview.apk
repo="repos/$GITHUB_REPOSITORY"
[[ "$(gh api "$repo/commits/main" --jq .sha)" == "$GITHUB_SHA" ]] || { echo "Superseded build"; exit 0; }
notes="Separate Android preview (ai.hermes.bridge.preview71). Your original installation is independent. This build may use a fresh signing certificate, so future previews can require removing the old preview and losing its local data. Direct AI can now resolve contact calls and WhatsApp messages locally. Review the number and text once. Hermes taps Send only if the WhatsApp chat and draft match. The chat header phone icon returns to the voice home page. Open Studio under the menu. Optional AI phone calls require a configured voice relay and cost money. See README for data sharing and setup."
gh release create "$tag" --target "$GITHUB_SHA" --title "Hermes Bridge 7.1 · Preview $GITHUB_RUN_NUMBER" \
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
gh api --paginate "$repo/releases?per_page=100" --jq '.[] | select(.draft==false and (.tag_name | test("^v[0-9.]+-preview[.][0-9]+[.][0-9]+$")) and (.name | startswith("Hermes Bridge ")) and (.assets | any(.name | endswith(".apk"))) and (.assets | all(.name | test("^Hermes-Bridge-.*[.]apk([.]sha256)?$")))) | .tag_name' > "$dir/previous"
while IFS= read -r old; do
  [[ -z "$old" || "$old" == "$tag" ]] && continue
  [[ "$(gh api "$repo/releases/latest" --jq .tag_name)" == "$tag" ]] || exit 1
  gh release delete "$old" --cleanup-tag --yes
done < "$dir/previous"
echo "Remaining release tags"
gh api --paginate "$repo/releases?per_page=100" --jq '.[].tag_name'
