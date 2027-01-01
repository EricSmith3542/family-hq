#!/usr/bin/env bash
# Runs before anything that costs money, and exits with 1 if this run may not go on. Tells
# GitHub why, as `failure` and `detail`.
#
# First come the branch and the set-up. Those checks find mistakes. What keeps the Claude
# secret from other branches is GitHub's rule for the environment, not this script.
#
# A run may go on if fewer than the limit were asked for in the 24 hours before it. The count
# comes from GitHub's own list, on every branch. Runs that never reached Claude are left out,
# such as those stopped here. Whatever cannot be read or recognised counts, or stops the run.
set -euo pipefail

limit=5 # Unless the repository variable FEATURE_BOT_DAILY_RUNS is a number from 1 to 99.

fail() {
  printf 'failure=%s\ndetail=%s\n' "$1" "$2" >> "$GITHUB_OUTPUT"
  echo "Stopped before Claude started: $1. $2" >&2
  exit 1
}
unreadable() {
  fail limit_check 'The runs of the last 24 hours could not be counted, so nothing was started. Try again later.'
}

# A tag can also be called main, so this is the full name.
[[ $GITHUB_REF == refs/heads/main ]] || fail branch 'The bot runs only from the main branch.'

[[ $SECRET_FOR_ALL == false ]] ||
  fail setup 'A Claude secret is saved for the whole repository, so other branches can use it. Delete it there, and follow "Set up" in the README of the bot.'
# Anyone may read these. GitHub would make a missing environment itself, without any rule.
environment() { gh api "repos/$GITHUB_REPOSITORY/environments/feature-bot$1"; }
if [[ $(environment '' | jq '.deployment_branch_policy.custom_branch_policies') != true ||
  $(environment /deployment-branch-policies | jq -c '[.branch_policies[] | [.type, .name]]') != '[["branch","main"]]' ]]; then
  fail setup 'The environment feature-bot is missing, is not limited to main, or could not be read. Follow "Set up" in the README of the bot.'
fi

# publish.sh checks this again.
[[ $REQUEST_ID =~ ^[A-Za-z0-9-]{1,40}$ ]] || fail request_id 'Use 1 to 40 letters, numbers and dashes.'

if [[ ${DAILY_RUNS:-} =~ ^[1-9][0-9]?$ ]]; then
  limit=$DAILY_RUNS
elif [[ -n ${DAILY_RUNS:-} ]]; then
  echo "FEATURE_BOT_DAILY_RUNS is not a number from 1 to 99, so the limit is $limit."
fi

list() { gh api --paginate "repos/$GITHUB_REPOSITORY/actions/$1"; }

# The jobs of every attempt, because running a run again does not undo what it cost.
never_reached_claude() { # never_reached_claude RUN_ID CONCLUSION
  local answer
  answer=$(list "runs/$1/jobs?filter=all&per_page=100" | jq -rs --arg conclusion "$2" '
    (map(.jobs[]) | unique_by(.id)) as $jobs |
    if .[0].total_count != ($jobs | length) then error("Some jobs are missing.")
    elif $jobs == [] then $conclusion == "cancelled"
    else all($jobs[];
      .name == "Check the limit" or .name == "Report" or
      ((.conclusion == "skipped" or .conclusion == "cancelled") and (.steps | length) == 0))
    end') || unreadable
  [[ $answer == true ]]
}

# Up to when this run was asked for, not until now. Runs wait for each other, so several
# started at once would otherwise all count each other.
query=$(list "runs/$GITHUB_RUN_ID" | jq -r '
  "workflows/\(.workflow_id)/runs?per_page=100&created=" +
  "\(.created_at | fromdateiso8601 - 86400 | todateiso8601)..\(.created_at)"') || unreadable
# GitHub lists at most 1,000. This run must be in the list, or the list is wrong.
earlier=$(list "$query" | jq -rs --argjson id "$GITHUB_RUN_ID" '
  (map(.workflow_runs[]) | unique_by(.id)) as $runs |
  if .[0].total_count != ($runs | length) or ($runs | length) >= 1000 then error("Some runs are missing.") else . end |
  (first($runs[] | select(.id == $id)) // error("This run is missing.")).run_number as $number |
  $runs | map(select(.run_number < $number)) | sort_by(-.run_number)[] |
  "\(.id) \(.status) \(.conclusion) \(.created_at)"') || unreadable

count=0
while read -r id status conclusion created; do
  [[ -n $id ]] || continue
  if [[ $status == completed ]] && never_reached_claude "$id" "$conclusion"; then continue; fi
  count=$((count + 1))
  if ((count == limit)); then
    # Rounded up to a whole minute.
    again=$(jq -nr --arg created "$created" '$created | fromdateiso8601 + 86400 + 60 | strftime("%Y-%m-%d %H:%M UTC")') || unreadable
    fail daily_limit "The daily limit of $limit runs was reached. Try again after $again."
  fi
done <<< "$earlier"

echo "This is run $((count + 1)) of $limit in 24 hours."
