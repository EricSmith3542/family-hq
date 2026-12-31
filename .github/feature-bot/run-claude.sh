#!/usr/bin/env bash
# Runs Claude once: run-claude.sh plan|build OUTPUT < request
#
# Writes Claude's answer to OUTPUT. If it fails, tells GitHub why, as `failure` and
# `detail`, and exits with 1.
set -euo pipefail

mode=$1
output=$2
here=$(cd "$(dirname "$0")" && pwd)

fail() {
  # One line only, because each line of this file is a separate setting.
  local detail
  detail=$(printf '%s' "${2:-}" | tr '\r\n' '  ' | cut -c1-300)
  printf 'failure=%s\ndetail=%s\n' "$1" "$detail" >> "$GITHUB_OUTPUT"
  echo "Claude did not finish: $1. $detail" >&2
  exit 1
}

# An API key is used if there is one, and otherwise the subscription. Only one is passed
# on, so it is always clear which one pays.
if [[ -n ${ANTHROPIC_API_KEY:-} ]]; then
  secret=$ANTHROPIC_API_KEY
  unset CLAUDE_CODE_OAUTH_TOKEN
  echo 'Using the API key.'
elif [[ -n ${CLAUDE_CODE_OAUTH_TOKEN:-} ]]; then
  secret=$CLAUDE_CODE_OAUTH_TOKEN
  unset ANTHROPIC_API_KEY
  echo 'Using the subscription.'
else
  fail sign_in 'No Claude token or API key is set up.'
fi

case $mode in
  # Reads files in this folder, and nothing else.
  plan) options=(--restricted --tools 'Read,Glob,Grep' --allowedTools 'Read,Glob,Grep') ;;
  # Runs any command. This is safe only because the computer is temporary, holds no
  # household data, and has no write access to GitHub.
  # Tools are listed because the scrub below turns off --permission-mode.
  build) options=(--allowedTools 'Bash,Read,Edit,Write,Glob,Grep,WebFetch,WebSearch') ;;
  *) echo "Unknown mode: $mode" >&2; exit 2 ;;
esac

# Never add --bare, which ignores the subscription.
# The scrub keeps the token away from the commands that Claude runs.
status=0
answer=$(
  env -u GITHUB_OUTPUT -u GITHUB_ENV -u GITHUB_PATH -u GITHUB_STEP_SUMMARY \
    CLAUDE_CODE_SUBPROCESS_ENV_SCRUB=1 DISABLE_AUTOUPDATER=1 CLAUDE_CODE_DISABLE_NONESSENTIAL_TRAFFIC=1 \
    timeout --kill-after=30s "${TIME_LIMIT:-20m}" \
    claude -p "${options[@]}" \
    --model "${MODEL:-sonnet}" \
    --append-system-prompt "$(cat "$here/$mode.md")" \
    --json-schema "$(cat "$here/$mode.schema.json")" \
    --output-format json --permission-prompts none --strict-mcp-config --no-session-persistence
) || status=$?

[[ $status == 124 || $status == 137 ]] && fail time_limit

if ! jq -e '.is_error == false and .structured_output' <<< "$answer" > /dev/null 2>&1; then
  message=$(jq -r '.result // empty' <<< "$answer" 2> /dev/null || true)
  message=${message//"$secret"/***}
  shopt -s nocasematch
  if [[ $(jq -r '.is_error' <<< "$answer" 2> /dev/null) != true ]]; then
    fail other
  elif [[ $message =~ (hit\ your.*limit|usage\ limit|rate\ limit|credit\ balance) ]]; then
    fail limit "$message"
  elif [[ $message =~ (/login|api\ key|authentication|oauth) ]]; then
    fail sign_in "$message"
  fi
  fail other "$message"
fi

jq '.structured_output' <<< "$answer" > "$output"

# What Claude leaves behind is published, so it must never include the token.
if grep -qF -- "$secret" "$output" || { [[ $mode == build ]] &&
  { git add --all && git diff --cached --binary "$GITHUB_SHA"; } | grep -F -- "$secret" > /dev/null; }; then
  rm -f "$output"
  fail other 'The result contained the Claude token, so it was thrown away.'
fi
