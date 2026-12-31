#!/usr/bin/env bash
# Looks for files that can do harm before anything is merged, such as when someone opens or
# starts the branch: changed-files.sh
#
# Reads the changes that are staged in Git, not what Claude says about them. If one is
# refused, says which to GitHub, as `failure` and `detail`, and exits with 1. Otherwise
# prints a warning for the pull request, or nothing if no file needs one.
set -euo pipefail
export LC_ALL=C      # Compare plain bytes, so that odd letters cannot hide.
shopt -s nocasematch # On a Mac, .Claude and .claude are the same folder.
set -f               # Keep the patterns below as they are written.

# Patterns, then the reason. Each matches a file or folder name anywhere in the repository,
# or only at the top if it starts with /.
refused='
.github | it decides what runs with access to secrets
.claude CLAUDE.md CLAUDE.local.md AGENTS.md .mcp.json .worktreeinclude | Claude Code loads it, and may run programs it names
orca.yaml orca.yml .cursor .codex .agents GEMINI.md | other AI tools load it, and may run programs it names
.vscode *.code-workspace .idea .devcontainer .envrc | opening the folder in an editor or terminal can run it
.gitattributes .gitmodules | Git acts on it, and it can hide changes from review
*.jar | it is a program that cannot be read in a review
'
flagged='
Dockerfile* *.dockerfile .dockerignore compose*.yaml compose*.yml docker-compose* | decides what Docker runs, and which files it can reach
Caddyfile* | decides who can reach the app
/sync | decides what data each person'\''s devices receive
identity application*.yaml application*.yml application*.properties | affects sign-in, or how the server protects data
migration *.sql | changes the database, which is hard to undo
*.gradle *.gradle.kts gradle gradlew gradle.properties buildSrc | runs whenever the server is built
package.json package-lock.json npm-shrinkwrap.json .npmrc yarn.lock .yarnrc* pnpm-* .pnpmfile* bun.lock* bunfig.toml | decides which packages are downloaded and what npm runs
*.config.* *.workspace.* tsconfig*.json .oxlintrc* .babelrc* .postcssrc* .eslintrc* | steers the web build, tests or lint, and may run code
*.sh *.bash *.zsh *.command *.bat *.cmd *.ps1 Makefile justfile | is a script that can run on your computer
.env* *.env | holds settings that Docker and the web build read
.gitignore | decides which private files stay out of Git
README* | has commands that people copy
'

# Letters that cannot break out of the list in the pull request, or look like something else.
plain() {
  local name=${1//[^A-Za-z0-9 ._\/+=,()-]/?}
  (( ${#name} <= 150 )) || name="${name:0:150}..."
  printf '%s' "$name"
}

# Finds the first line in a list that matches a path, and puts its reason in `reason`.
matches() { # matches LIST PATH
  local patterns pattern
  while IFS='|' read -r patterns reason; do
    reason=${reason# }
    for pattern in $patterns; do
      [[ $pattern == /* ]] || pattern="*/$pattern"
      # Unquoted, so that * works.
      [[ "/$2/" == $pattern/* ]] && return
    done
  done <<< "$1"
  reason=
  return 1
}

stop() {
  echo "$1" >&2
  printf 'failure=%s\ndetail=%s\n' "$2" "$1" >> "$GITHUB_OUTPUT"
  exit 1
}

# In a file first, because a failure inside a loop's input would go unnoticed. A renamed file
# is listed twice, under its old and new name.
list=$(mktemp)
trap 'rm -f "$list"' EXIT
git diff --cached --raw -z --no-renames --ignore-submodules=none HEAD > "$list" ||
  stop 'The list of changed files could not be read.' other

names=()
reasons=()
refusals=()
while IFS= read -r -d '' change; do
  IFS= read -r -d '' path || change=
  [[ $change =~ ^:[0-7]{6}\ ([0-7]{6})\ [0-9a-f]+\ [0-9a-f]+\ [AMDT]$ && -n $path ]] ||
    stop 'The list of changed files could not be understood.' other
  mode=${BASH_REMATCH[1]}
  name=$(plain "$path")

  if [[ $mode == 120000 || $mode == 160000 ]]; then
    refusals+=("$name (it is a link to another place)")
  elif [[ $path == *[[:cntrl:]]* ]]; then
    refusals+=("$name (its name has hidden characters)")
  elif matches "$refused" "$path"; then
    refusals+=("$name ($reason)")
  else
    if ! matches "$flagged" "$path"; then
      if [[ $path == *[!\ -~]* ]]; then
        reason='has unusual letters in its name, shown here as ?'
      elif [[ $mode == 100755 ]]; then
        reason='can be run as a program'
      fi
    fi
    names+=("$name")
    reasons+=("$reason")
  fi
done < "$list"

(( ${#names[@]} + ${#refusals[@]} > 0 )) || stop 'The list of changed files is empty.' other

if (( ${#refusals[@]} > 0 )); then
  printf 'Refused: %s\n' "${refusals[@]}" >&2
  more=
  (( ${#refusals[@]} == 1 )) || more=", and $((${#refusals[@]} - 1)) more"
  stop "The bot may not change ${refusals[0]}$more." protected_files
fi

# One line for each reason, so that many harmless files cannot bury an important one. Lines
# are kept short, because GitHub limits the length of a pull request's description.
seen='|'
for reason in "${reasons[@]}"; do
  [[ -z $reason || $seen == *"|$reason|"* ]] && continue
  [[ $seen == '|' ]] &&
    printf '## Look at these files first\n\nThey can affect your computer or who sees your data. Some can do so before you merge.\n\n'
  seen+="$reason|"
  count=0
  hidden=0
  line=
  for i in "${!names[@]}"; do
    [[ ${reasons[i]} == "$reason" ]] || continue
    count=$((count + 1))
    if (( count > 20 || ${#line} > 1000 )); then
      hidden=$((hidden + 1))
    else
      line+="${line:+, }\`${names[i]}\`"
    fi
  done
  (( hidden == 0 )) || line+=", and $hidden more"
  printf -- '- %s: %s\n' "$line" "$reason"
done
if [[ $seen != '|' ]]; then
  printf '\n**Read the diff before you open, build or start this branch, even as a preview.**\n\n---\n\n'
fi
