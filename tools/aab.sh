#!/bin/bash
# The file for Google Play is not for everybody, so it never lies in this public repository's releases. It goes:
#   with the secret PRIVATE_TOKEN    into a release of the private repository, where only its owner can open it
#   without it                       sealed for the maker of the game (tools/aab.crt) onto the branch "aab", which nobody else can read
set -e; F=$1; V=$2; P=${PRIVATE_REPO:-Iyanazka/everwyn-source}; [ -s "$F" ] || { echo "::error::Tidak ada AAB"; exit 1; }
if [ -n "$PRIVATE_TOKEN" ]; then
  [ "$(GH_TOKEN=$PRIVATE_TOKEN gh api "repos/$P" --jq .private)" = true ] || { echo "::error::$P tidak bisa dibuka dengan PRIVATE_TOKEN, atau repo itu tidak privat"; exit 1; }
  export GH_TOKEN=$PRIVATE_TOKEN; cp "$F" "Everwyn-PlayStore.aab"
  if gh release view "$V" -R "$P" >/dev/null 2>&1; then gh release upload "$V" Everwyn-PlayStore.aab -R "$P" --clobber; else gh release create "$V" Everwyn-PlayStore.aab -R "$P" --title "AAB $V" --notes "File untuk Play Console."; fi
  echo "The AAB is in the private repository"; exit 0
fi
T=$(mktemp -d); openssl cms -encrypt -binary -stream -aes-256-cbc -outform DER -in "$F" -out "$T/all" tools/aab.crt
mkdir "$T/b"; split -b 45m -d "$T/all" "$T/b/aab."; (cd "$T/b"; echo "$V" > versi.txt; sha256sum aab.* > sha256.txt; git init -q -b aab .; git config user.name github-actions; git config user.email actions@users.noreply.github.com; git add .; git commit -qm "$V"; git push -qf "https://x-access-token:$GH_TOKEN@github.com/$GITHUB_REPOSITORY" aab)
rm -r "$T"; echo "The AAB is sealed on the branch aab"
