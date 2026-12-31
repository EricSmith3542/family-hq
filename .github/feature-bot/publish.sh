#!/usr/bin/env bash
# Opens a pull request with what Claude built: publish.sh FOLDER
#
# This is the only part of the bot that can write to GitHub. Claude does not run here, and
# neither does anything it wrote. It never merges, and must never be given a way to.
set -euo pipefail

folder=$1
[[ $REQUEST_ID =~ ^[A-Za-z0-9-]{1,40}$ ]] || { echo 'The request ID is not valid.' >&2; exit 1; }

# Only into Git's list of changes, so that no file here is replaced.
git apply --cached --whitespace=nowarn "$folder/change.patch"
if [[ -n $(git diff --cached --no-renames --name-only -- ':(icase).github') ]]; then
  echo 'failure=protected_files' >> "$GITHUB_OUTPUT"
  echo 'Refused: the change touches .github/, which decides what runs with access to secrets.' >&2
  exit 1
fi

# Stops GitHub from notifying whoever has a name that the text happens to mention.
quiet() { sed $'s/@/@\u200b/g'; }

title=$(jq -r '.title' "$folder/build.json" | tr '\r\n' '  ' | cut -c1-100 | quiet)
{
  jq -r '.summary' "$folder/build.json"
  jq -r 'if (.assumptions | length) > 0 then "\n## Assumptions\n" + (.assumptions | map("- " + .) | join("\n")) else empty end,
    if (.not_done | length) > 0 then "\n## Not done\n" + (.not_done | map("- " + .) | join("\n")) else empty end' "$folder/build.json"
  printf '\n## Checks run by the bot\n- Server: %s\n- Web: %s\n- Browser: %s\n' "$SERVER_CHECK" "$WEB_CHECK" "$BROWSER_CHECK"
  printf '\n## The request\n'
  sed 's/^/> /' <<< "$CONVERSATION"
  printf '\n---\nBuilt from a feature request in the app ([run](%s)). Review it before merging.\n' "$RUN_URL"
  printf 'Press **Approve workflows to run** to start the tests.\n'
  printf '\n🤖 Generated with [Claude Code](https://claude.com/claude-code)\n'
} | quiet > "$folder/body.md"

draft=()
if [[ $SERVER_CHECK != success || $WEB_CHECK != success || $BROWSER_CHECK != success ]]; then
  draft=(--draft)
fi

branch="feature-request/$REQUEST_ID-$RUN_ID"
git switch --quiet --create "$branch"
git -c user.name='github-actions[bot]' -c user.email='41898282+github-actions[bot]@users.noreply.github.com' \
  commit --quiet -m "$title" -m 'Co-Authored-By: Claude <noreply@anthropic.com>'
git push --quiet origin "HEAD:refs/heads/$branch"

url=$(gh pr create --base main --head "$branch" --title "$title" --body-file "$folder/body.md" ${draft[@]+"${draft[@]}"})
echo "pr_url=$url" >> "$GITHUB_OUTPUT"
