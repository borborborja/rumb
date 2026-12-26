#!/usr/bin/env bash
# Older Rumb versions select the first APK in the API response. Keep phone first in
# both lexicographic and upload order, and validate GitHub's response before publication.
set -euo pipefail
test "$GITHUB_REF_TYPE" = tag
tag=$GITHUB_REF_NAME
[[ "$tag" =~ ^v[0-9]+\.[0-9]+\.[0-9]+$ ]]
phone="Rumb-$tag.apk"
watch="WearOS-Rumb-$tag.apk"
(cd dist && sha256sum -c SHA256SUMS)
notes=".github/releases/$tag.md"
if test -f "$notes"; then
    gh release create "$tag" --verify-tag --draft --title "Rumb $tag" --notes-file "$notes"
else
    gh release create "$tag" --verify-tag --draft --title "Rumb $tag" --generate-notes
fi
id=$(gh release view "$tag" --json databaseId --jq '.databaseId')
gh release upload "$tag" "dist/$phone"
gh release upload "$tag" "dist/$watch"

verify_assets() {
    local draft=$1
    gh api "repos/$GITHUB_REPOSITORY/releases/$id" | jq -e \
        --arg phone "$phone" --arg watch "$watch" --arg tag "$tag" --argjson draft "$draft" \
        --arg phone_hash "sha256:$(sha256sum "dist/$phone" | cut -d' ' -f1)" \
        --arg watch_hash "sha256:$(sha256sum "dist/$watch" | cut -d' ' -f1)" \
        '.tag_name == $tag and .draft == $draft and (.prerelease | not)
         and [.assets[].name] == [$phone, $watch]
         and [.assets[].state] == ["uploaded", "uploaded"]
         and [.assets[].digest] == [$phone_hash, $watch_hash]'
}
verify_assets true
gh release edit "$tag" --draft=false --latest
verify_assets false
