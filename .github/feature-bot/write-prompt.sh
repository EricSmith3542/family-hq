#!/usr/bin/env bash
# Prints what to ask Claude: write-prompt.sh plan, or write-prompt.sh build PLAN_FILE
#
# The request must stay out of the log, which is public. GitHub prints each step's script and
# `env` there, so this reads the request from the file about the event instead. Never print it
# anywhere else.
set -euo pipefail

request=$(jq -er '.inputs.conversation | strings | select(. != "")' "$GITHUB_EVENT_PATH" 2> /dev/null) || {
  printf 'failure=other\ndetail=The request could not be read.\n' >> "$GITHUB_OUTPUT"
  echo 'The request could not be read.' >&2
  exit 1
}

printf '# The request\n\n%s\n' "$request"
if [[ $1 == build ]]; then
  printf '\n# The plan\n\n'
  jq -r '.plan, (.questions[] | "- Not answered: \(.question) Assume: \(.assumption)")' "$2"
elif [[ ${SKIP_QUESTIONS:-} == true ]]; then
  printf '\n# No questions\n\nThey chose to start without questions. Set enough_detail to true and list your assumptions in the plan.\n'
fi
