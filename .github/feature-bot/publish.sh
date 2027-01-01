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
# Stops here if a file is refused.
warning=$("$(dirname "$0")/changed-files.sh")

# The request itself is not shown, because this page is public. Everything below that Claude
# wrote is shown as an indented code block. GitHub shows those exactly as written, and only a
# line without the indent can end one. So every line gets the indent, and no other Markdown or
# HTML needs to be known here.
read -r -d '' functions <<'JQ' || true
# Leaves out characters that are invisible or change the direction of text.
def visible: gsub("\r\n?|\\p{Zl}|\\p{Zp}"; "\n") | gsub("(?![\n\t])[\\p{Cc}\\p{Cf}\\p{Co}]"; "");
# Puts an invisible space in anything that could notify someone or link to or close an issue,
# because GitHub reads more than what it shows.
def unlinked: gsub("(?<sign>@|#|://|[Gg][Hh]-)"; "\(.sign)\u200b");
def section($heading; $longest):
  # Cut before the slow steps below, and again after them, because they add to it.
  (length > $longest) as $cut | .[:$longest]
  | visible | select($cut or test("\\S"))
  | gsub("(?<line>[^\n]{60,100}) +"; "\(.line)\n") # Code blocks do not wrap.
  | unlinked | gsub("(?<start>^|\n)"; "\(.start)    ")
  | if $cut or length > $longest then .[:$longest] + "\n\n    [Too long. The rest is left out.]" else . end
  | "\n### \($heading)\n\n\(.)";
def list: map("- " + .) | join("\n");
# Only letters, numbers and simple marks, because this is also the commit message, where words
# like "Fixes #1" and "[skip ci]" are instructions.
def title:
  .[:1000] | visible | gsub("[^\\p{L}\\p{N} ,.'()/+-]"; " ") | gsub("(?i)gh-(?=[0-9])"; "GH ")
  | gsub(" +"; " ") | .[:100] | gsub("^ | $"; "");
JQ

title=$(jq -r "$functions .title | title" "$folder/build.json")
[[ $title == *[[:alnum:]]* ]] || title="Feature request $REQUEST_ID"

{
  # First, so that nothing Claude wrote can hide it.
  [[ -z $warning ]] || printf '%s\n\n' "$warning"
  printf '## Checks run by the bot\n\n- Server: %s\n- Web: %s\n- Browser: %s\n' "$SERVER_CHECK" "$WEB_CHECK" "$BROWSER_CHECK"
  printf '\nBuilt from feature request %s in the app ([run](%s)). The request is not shown, because this page is public. Review it before merging: the checks run code that Claude wrote, so a harmful change could make them pass.\n' "$REQUEST_ID" "$RUN_URL"
  printf '\nPress **Approve workflows to run** to start the tests.\n'
  printf '\n🤖 Generated with [Claude Code](https://claude.com/claude-code)\n'
  printf '\n---\n\n## Written by Claude\n'
  printf '\nEverything below is its text, shown without formatting. It does not prove that any check passed.\n'
  # GitHub allows 65,536 characters. These add up to far less, even if each one counts twice.
  jq -r "$functions"'
    (.summary | section("What Claude says it changed"; 10000)),
    (.assumptions | list | section("What Claude assumed"; 3000)),
    (.not_done | list | section("What Claude says is not done"; 3000))' "$folder/build.json"
} > "$folder/body.md"

draft=()
if [[ -n $warning || $SERVER_CHECK != success || $WEB_CHECK != success || $BROWSER_CHECK != success ]]; then
  draft=(--draft)
fi

branch="feature-request/$REQUEST_ID-$RUN_ID"
git switch --quiet --create "$branch"
git -c user.name='github-actions[bot]' -c user.email='41898282+github-actions[bot]@users.noreply.github.com' \
  commit --quiet -m "$title" -m 'Co-Authored-By: Claude <noreply@anthropic.com>'
git push --quiet origin "HEAD:refs/heads/$branch"

url=$(gh pr create --base main --head "$branch" --title "$title" --body-file "$folder/body.md" ${draft[@]+"${draft[@]}"})
echo "pr_url=$url" >> "$GITHUB_OUTPUT"
