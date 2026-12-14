#!/usr/bin/env bash
# Publish the GitHub release of a tag on a slow, broken connection.
#
# The APK weighs some 37 MB and GitHub resumes no upload: one cut starts again from nothing. So the
# release is made a draft first, which nobody sees; the APK goes up alone, with no time limit, as
# often as it takes; and the release is published only once the file GitHub holds is the one built,
# by its size and its SHA-256. Run again after a stop, it takes up the draft already there.
#
# Run it in the background, nothing else sending meanwhile (a git push first, or after).
#
# Usage: scripts/publish_release.sh v0.9.15 tmp/release-notes-0.9.15.txt
set -uo pipefail

tag=${1:?the tag, v0.9.15}
notes=${2:?the file of the release notes}
repo=badibam/treelune
apk="$HOME/.cache/treelune/release/$tag/app/build/outputs/apk/release/treelune-$tag.apk"
name=$(basename "$apk")
[ -f "$apk" ] || { echo "No APK at $apk: ./run release-tag $tag first"; exit 1; }
[ -f "$notes" ] || { echo "No notes at $notes"; exit 1; }
want="uploaded $(stat -c %s "$apk") sha256:$(sha256sum "$apk" | cut -d' ' -f1)"

online() { until gh api rate_limit >/dev/null 2>&1; do sleep 15; done; }
# The release of the tag, draft included, which the API finds by no address of its own
release() { gh api "repos/$repo/releases" --jq "[.[] | select(.tag_name == \"$tag\")][0] // empty | $1"; }
held() { release ".assets[] | select(.name == \"$name\") | \"\(.state) \(.size) \(.digest)\""; }

for attempt in $(seq 1 10); do
  online
  id=$(release .id) || continue
  if [ -z "$id" ]; then
    gh release create "$tag" --repo "$repo" --draft --verify-tag --title "$tag" --notes-file "$notes" || continue
  fi
  if [ "$(held)" != "$want" ]; then
    echo "$(date +%T) upload, attempt $attempt"
    gh release upload "$tag" "$apk" --repo "$repo" --clobber
    online
  fi
  if [ "$(held)" = "$want" ]; then
    gh release edit "$tag" --repo "$repo" --draft=false --latest && echo "$(date +%T) published, its APK verified" && exit 0
  fi
done
echo "Not published: the draft is kept, run this again"
exit 1
