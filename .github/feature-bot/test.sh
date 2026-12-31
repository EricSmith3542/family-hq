#!/usr/bin/env bash
# Tests the bot's scripts with a made-up Claude and GitHub. Needs only Git and jq.
set -euo pipefail

here=$(cd "$(dirname "$0")" && pwd)
work=$(mktemp -d)
trap 'rm -rf "$work"' EXIT
mkdir "$work/bin"
export PATH="$work/bin:$PATH" GITHUB_OUTPUT="$work/output"
export GIT_CONFIG_GLOBAL=/dev/null GIT_AUTHOR_NAME=t GIT_AUTHOR_EMAIL=t@example.com GIT_COMMITTER_NAME=t GIT_COMMITTER_EMAIL=t@example.com

cat > "$work/bin/timeout" <<'S'
#!/usr/bin/env bash
[[ -n ${FAKE_TIMEOUT:-} ]] && exit 124
shift 2
exec "$@"
S
cat > "$work/bin/claude" <<'S'
#!/usr/bin/env bash
cat > /dev/null
echo "key=${ANTHROPIC_API_KEY:-} token=${CLAUDE_CODE_OAUTH_TOKEN:-} output=${GITHUB_OUTPUT:-} args=$*" > "$SEEN"
[[ -n ${LEAK_IN_FILE:-} ]] && echo "$LEAK_IN_FILE" > leaked.txt
printf '%s' "$ANSWER"
[[ $ANSWER != *'"is_error":true'* ]]
S
cat > "$work/bin/gh" <<'S'
#!/usr/bin/env bash
printf '%s\n' "$*" >> "$GH_CALLS"
echo https://github.com/example/app/pull/1
S
chmod +x "$work"/bin/*
export SEEN="$work/seen" GH_CALLS="$work/gh-calls"

passed=0
check() { # check NAME COMMAND...
  local name=$1
  shift
  if "$@"; then passed=$((passed + 1)); else echo "FAILED: $name" >&2; cat "$work/log" >&2; exit 1; fi
}
has() { grep -qF -- "$2" "$1"; }
lacks() { ! grep -qF -- "$2" "$1"; }

new_repo() {
  rm -rf "$work/repo" "$work/origin" "$work/built"
  git init --quiet --bare "$work/origin"
  git init --quiet -b main "$work/repo"
  cd "$work/repo"
  mkdir -p .github/workflows
  echo old > app.txt
  echo old > .github/workflows/tests.yml
  git add --all
  git commit --quiet -m start
  git remote add origin "$work/origin"
  git push --quiet origin main
  GITHUB_SHA=$(git rev-parse HEAD)
  export GITHUB_SHA
  : > "$GITHUB_OUTPUT"
  : > "$GH_CALLS"
}

# --- Running Claude ---
ok='{"is_error":false,"structured_output":{"title":"Add meals"}}'
claude_run() { # claude_run MODE, and returns whether it worked
  echo request | "$here/run-claude.sh" "$1" "$work/answer.json" > "$work/log" 2>&1
}
claude_fails() { ! claude_run "$1"; }
unset ANTHROPIC_API_KEY CLAUDE_CODE_OAUTH_TOKEN

new_repo
export ANSWER=$ok
check 'nothing set up fails' claude_fails plan
check 'nothing set up says so' has "$GITHUB_OUTPUT" 'failure=sign_in'

new_repo
export CLAUDE_CODE_OAUTH_TOKEN=made-up-token ANTHROPIC_API_KEY=
check 'the subscription works' claude_run plan
check 'the answer is saved' has "$work/answer.json" 'Add meals'
check 'the subscription is used' has "$SEEN" 'key= token=made-up-token output= '
check 'planning is restricted' has "$SEEN" '--restricted --tools Read,Glob,Grep'
check 'planning cannot run commands' lacks "$SEEN" Bash
export ANTHROPIC_API_KEY=made-up-key
check 'an API key works' claude_run plan
check 'an API key replaces the subscription' has "$SEEN" 'key=made-up-key token= '
export ANTHROPIC_API_KEY=

new_repo
export ANSWER='{"is_error":true,"result":"You'"'"'ve hit your session limit · resets 3:45pm"}'
check 'a reached limit fails' claude_fails build
check 'a reached limit says so' has "$GITHUB_OUTPUT" 'failure=limit'
check 'a reached limit says when it ends' has "$GITHUB_OUTPUT" 'resets 3:45pm'
new_repo
export ANSWER='{"is_error":true,"result":"Please run /login · API Error: 401"}'
check 'an expired token fails' claude_fails plan
check 'an expired token says so' has "$GITHUB_OUTPUT" 'failure=sign_in'
new_repo
export ANSWER='{"is_error":false,"result":"No."}'
check 'a missing answer fails' claude_fails plan
check 'a missing answer says so' has "$GITHUB_OUTPUT" 'failure=other'
new_repo
export ANSWER=$ok
FAKE_TIMEOUT=1 check 'running too long fails' claude_fails build
check 'running too long says so' has "$GITHUB_OUTPUT" 'failure=time_limit'

new_repo
export ANSWER='{"is_error":false,"structured_output":{"title":"made-up-token"}}'
check 'a token in the answer fails' claude_fails plan
check 'the answer with a token is removed' test ! -e "$work/answer.json"
new_repo
export ANSWER=$ok
LEAK_IN_FILE=made-up-token check 'a token in a changed file fails' claude_fails build
check 'the answer beside it is removed' test ! -e "$work/answer.json"

# --- Opening the pull request ---
export REQUEST_ID=abc-123 RUN_ID=7-1 RUN_URL=https://example.com/run CONVERSATION='Please add meals, @someone'
export SERVER_CHECK=success WEB_CHECK=success BROWSER_CHECK=success
collect() {
  mkdir "$work/built"
  git add --all
  git diff --cached --binary "$GITHUB_SHA" > "$work/built/change.patch"
  git reset --quiet --hard "$GITHUB_SHA"
  echo '{"title":"Add meals","summary":"Meals.","assumptions":["Dinner only"],"not_done":[]}' > "$work/built/build.json"
}
publish() { "$here/publish.sh" "$work/built" > "$work/log" 2>&1; }
refused() { ! publish; }
branch_count() { [[ $(git -C "$work/origin" for-each-ref refs/heads | wc -l) -eq $1 ]]; }

new_repo
echo new > app.txt
echo meals > meals.txt
collect
check 'a change is published' publish
check 'the branch has the change' test "$(git -C "$work/origin" show feature-request/abc-123-7-1:meals.txt)" = meals
check 'main is untouched' test "$(git -C "$work/origin" rev-parse main)" = "$GITHUB_SHA"
check 'the address is passed on' has "$GITHUB_OUTPUT" 'pr_url=https://github.com/example/app/pull/1'
check 'GitHub is asked once' test "$(wc -l < "$GH_CALLS")" -eq 1
check 'only to open a pull request' has "$GH_CALLS" 'pr create --base main'
check 'it is not a draft' lacks "$GH_CALLS" --draft
check 'assumptions are shown' has "$work/built/body.md" '- Dinner only'
check 'nobody is mentioned' lacks "$work/built/body.md" '@someone'

new_repo
echo new > app.txt
collect
BROWSER_CHECK=failure check 'a failing change is published' publish
check 'a failing change is a draft' has "$GH_CALLS" --draft

for kind in edit add move; do
  new_repo
  case $kind in
    edit) echo new > .github/workflows/tests.yml ;;
    add) echo new > .github/workflows/extra.yml ;;
    move) git mv .github/workflows/tests.yml tests.yml ;;
  esac
  collect
  check "$kind in .github is refused" refused
  check "$kind in .github says so" has "$GITHUB_OUTPUT" 'failure=protected_files'
  check "$kind in .github pushes nothing" branch_count 1
  check "$kind in .github opens nothing" test ! -s "$GH_CALLS"
done

new_repo
echo new > app.txt
collect
REQUEST_ID='../main' check 'an odd request ID is refused' refused
check 'an odd request ID pushes nothing' branch_count 1

echo "All $passed checks passed."
