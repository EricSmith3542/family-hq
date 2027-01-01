#!/usr/bin/env bash
# Runs Claude once, from the checkout: run-claude.sh plan|build FOLDER < request
#
# Writes Claude's answer to FOLDER/plan.json or FOLDER/build.json, and what it changed to
# FOLDER/change.patch. If it fails, tells GitHub why, as `failure` and `detail`, and exits
# with 1. Needs setup.sh first.
#
# Claude works on a copy of the checkout, as a separate user. It cannot change this script,
# the prompts or the checkout, and nothing it wrote runs here. Its own process does hold the
# token. See "Who can read the Claude token" in README.md.
set -euo pipefail

mode=$1
output=$2/$mode.json
patch=$2/change.patch
here=$(cd "$(dirname "$0")" && pwd)
checkout=$PWD
home=${FEATURE_BOT_HOME:-/srv/feature-bot}
work=$home/work

fail() {
  # One line only, because each line of this file is a separate setting.
  local detail
  detail=$(printf '%s' "${2:-}" | tr '\r\n' '  ' | cut -c1-300)
  printf 'failure=%s\ndetail=%s\n' "$1" "$detail" >> "$GITHUB_OUTPUT"
  # GitHub treats ##[ in a log as a command, even in the middle of a line.
  echo "Claude did not finish: $1. ${detail//'##['/[}" >&2
  exit 1
}

# An API key is used if there is one, and otherwise the subscription. Only one is passed
# on, so it is always clear which one pays.
if [[ -n ${ANTHROPIC_API_KEY:-} ]]; then
  name=ANTHROPIC_API_KEY
  echo 'Using the API key.'
elif [[ -n ${CLAUDE_CODE_OAUTH_TOKEN:-} ]]; then
  name=CLAUDE_CODE_OAUTH_TOKEN
  echo 'Using the subscription.'
else
  fail sign_in 'No Claude token or API key is set up.'
fi
secret=${!name}

case $mode in
  # Reads files in this folder, and nothing else.
  plan) options=(--restricted --tools 'Read,Glob,Grep' --allowedTools 'Read,Glob,Grep') ;;
  # Runs any command, as a user that can do little. The computer is temporary, and holds no
  # household data. Tools are listed because the scrub below turns off --permission-mode.
  build) options=(--allowedTools 'Bash,Read,Edit,Write,Glob,Grep,WebFetch,WebSearch') ;;
  *) echo "Unknown mode: $mode" >&2; exit 2 ;;
esac

# Runs a command as the feature-bot user. It can write only to its home and its copy of the
# checkout, and cannot see other users' processes or the files of the user that runs GitHub's
# steps. It cannot use sudo. Anything it leaves running is stopped.
isolated() {
  sudo systemd-run --quiet --pipe --wait --collect --expand-environment=no \
    --uid=feature-bot --gid=feature-bot --working-directory="$work" \
    --setenv=PATH="$PATH" --setenv=JAVA_HOME="${JAVA_HOME:-}" --setenv=LANG=C.UTF-8 \
    --setenv=GIT_CONFIG_GLOBAL=/dev/null --setenv=GIT_CONFIG_NOSYSTEM=1 \
    --property=NoNewPrivileges=yes --property=ProtectSystem=strict --property=PrivateTmp=yes \
    --property=ProtectProc=invisible --property=ReadWritePaths="$home/home $work" \
    --property=ReadOnlyPaths="$work/.git" \
    --property=InaccessiblePaths="$HOME -/run/docker.sock" \
    -- "$@"
}

sudo rm -rf "$work"
sudo cp -R "$checkout" "$work"
sudo chown -R feature-bot:feature-bot "$work"

# Without this, Claude Code could not hide its own process from the commands it runs.
isolated bwrap --ro-bind / / --dev /dev --proc /proc --unshare-pid true < /dev/null ||
  fail other 'Commands cannot be isolated on this computer.'

# The token goes in through a pipe, because other users can see a command's arguments.
#
# Never add --bare, which ignores the subscription. The scrub hides the token, and Claude's
# own process, from the commands it runs. No settings are loaded, because the hooks in them
# would run outside that protection.
#
# What it prints as errors is dropped, because the log is public and it knows the request.
#
# Its commands can write only to the copy, /tmp, and these two folders for packages.
status=0
answer=$(
  { printf '%s\n%s\n' "$name" "$secret"; cat; } |
    isolated bash -c 'IFS= read -r name; IFS= read -r value; export "$name=$value"; exec "$@" 2> /dev/null' bash \
    env CLAUDE_CODE_SUBPROCESS_ENV_SCRUB=1 DISABLE_AUTOUPDATER=1 CLAUDE_CODE_DISABLE_NONESSENTIAL_TRAFFIC=1 \
    timeout --kill-after=30s "${TIME_LIMIT:-20m}" \
    claude -p "${options[@]}" \
    --model "${MODEL:-sonnet}" \
    --max-budget-usd "${BUDGET:-3}" \
    --append-system-prompt "$(cat "$here/$mode.md")" \
    --json-schema "$(cat "$here/$mode.schema.json")" \
    --setting-sources '' \
    --settings '{"sandbox":{"filesystem":{"allowWrite":["~/.gradle","~/.npm"]}}}' \
    --output-format json --permission-prompts none --strict-mcp-config --no-session-persistence
) || status=$?

# Only the leak check below still needs it, and commands started here cannot see `secret`.
unset ANTHROPIC_API_KEY CLAUDE_CODE_OAUTH_TOKEN
export -n secret

[[ $status == 124 || $status == 137 ]] && fail time_limit
[[ $(jq -r '.subtype' <<< "$answer" 2> /dev/null) == error_max_budget_usd ]] &&
  fail run_limit "Claude stopped at the limit for one run, about \$${BUDGET:-3}. Ask for something smaller."

if ! jq -e '.is_error == false and .structured_output' <<< "$answer" > /dev/null 2>&1; then
  message=$(jq -r '.result // empty' <<< "$answer" 2> /dev/null || true)
  # The message could repeat the request, so only known words and numbers from it are published.
  day='((mon|tue|wed|thu|fri|sat|sun|jan|feb|mar|apr|may|jun|jul|aug|sep|oct|nov|dec) )?([0-9]{1,2},? )?(at )?'
  known=
  shopt -s nocasematch
  if [[ $(jq -r '.is_error' <<< "$answer" 2> /dev/null) != true ]]; then
    fail other
  elif [[ $message =~ (hit\ your.*limit|usage\ limit|rate\ limit|credit\ balance) ]]; then
    [[ $message =~ resets\ $day[0-9]{1,2}(:[0-9]{2})?\ ?[ap]m ]] && known=${BASH_REMATCH[0]}
    fail limit "A limit of the Claude account was reached. $known"
  elif [[ $message =~ (/login|api\ key|authentication|oauth) ]]; then
    fail sign_in 'Claude refused the token or API key.'
  fi
  [[ $message =~ API\ Error:\ [0-9]{3} ]] && known=${BASH_REMATCH[0]}
  fail other "Claude Code stopped with exit code $status. $known"
fi

jq '.structured_output' <<< "$answer" > "$output"

if [[ $mode == build ]]; then
  # Git settings can start programs, so only the original checkout's are used. Any that
  # Claude left are deleted, and its .gitattributes files are ignored.
  sudo find "$work" -iname .git -prune -exec rm -rf {} +
  sudo chown -R "$(id -u)" "$work"
  chmod -R u+rwX "$work"
  trusted_git() {
    GIT_CONFIG_GLOBAL=/dev/null GIT_CONFIG_NOSYSTEM=1 GIT_ATTR_NOSYSTEM=1 \
      git -C "$work" --git-dir="$checkout/.git" --work-tree="$work" --attr-source="$GITHUB_SHA" "$@"
  }
  # While it hides its process, Claude Code leaves empty files such as .npmrc in the top folder.
  find "$work" -maxdepth 1 -type f -size 0 -print0 | while IFS= read -r -d '' file; do
    trusted_git cat-file -e "$GITHUB_SHA:${file##*/}" 2> /dev/null || rm -f "$file"
  done
  trusted_git add --all
  trusted_git diff --cached --binary --no-ext-diff --no-textconv "$GITHUB_SHA" > "$patch"
  [[ -s $patch ]] || fail no_changes
fi

# These files are published. This finds only an exact copy of the token.
for file in "$output" "$patch"; do
  if [[ -f $file ]] && grep -qF -f <(printf "%s" "$secret") -- "$file"; then
    rm -f "$output" "$patch"
    fail other 'The result contained the Claude token, so it was thrown away.'
  fi
done
