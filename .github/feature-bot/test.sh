#!/usr/bin/env bash
# Tests the bot's scripts with a made-up Claude, GitHub and token. Needs Git, jq and Ruby.
#
# The first part runs anywhere, with a stand-in for the separate user that Claude runs as.
# test-isolation.sh tests the real one. It changes the computer, so it runs only on GitHub.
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
# Stands in for the separate user: only the separate folder and the clean environment.
cat > "$work/bin/sudo" <<'S'
#!/usr/bin/env bash
case $1 in
  systemd-run)
    while [[ $1 != -- ]]; do
      [[ $1 == --working-directory=* ]] && cd "${1#*=}"
      shift
    done
    shift
    exec env -u ANTHROPIC_API_KEY -u CLAUDE_CODE_OAUTH_TOKEN -u GITHUB_OUTPUT "$@" ;;
  chown) ;;
  *) exec "$@" ;;
esac
S
cat > "$work/bin/bwrap" <<'S'
#!/usr/bin/env bash
[[ -z ${FAKE_NO_ISOLATION:-} ]]
S
real_git=$(command -v git)
cat > "$work/bin/git" <<S
#!/usr/bin/env bash
if [[ \$* == *--git-dir=* ]]; then # Only run-claude.sh uses this.
  if env | grep -q '=made-up-token\$'; then echo yes; else echo no; fi >> "$work/git-saw-token"
fi
exec "$real_git" "\$@"
S
cat > "$work/bin/claude" <<'S'
#!/usr/bin/env bash
cat > "$SEEN.input"
echo "key=${ANTHROPIC_API_KEY:-} token=${CLAUDE_CODE_OAUTH_TOKEN:-} output=${GITHUB_OUTPUT:-} args=$*" > "$SEEN"
[[ -n ${CHANGE:-} ]] && env -u ANTHROPIC_API_KEY -u CLAUDE_CODE_OAUTH_TOKEN bash -c "$CHANGE" > /dev/null
printf '%s' "$ANSWER"
[[ $ANSWER != *'"is_error":true'* ]]
S
cat > "$work/bin/gh" <<'S'
#!/usr/bin/env bash
printf '%s\n' "$*" >> "$GH_CALLS"
echo https://github.com/example/app/pull/1
S
chmod +x "$work"/bin/*
export FEATURE_BOT_HOME="$work/bot" SEEN="$work/seen" GH_CALLS="$work/gh-calls"

passed=0
exec < /dev/null
check() { # check NAME COMMAND...
  local name=$1
  shift
  if "$@"; then passed=$((passed + 1)); else echo "FAILED: $name" >&2; cat "$work/log" >&2; exit 1; fi
}
has() { grep -qF -- "$2" "$1"; }
lacks() { ! grep -qF -- "$2" "$1"; }

new_repo() {
  cd "$work"
  rm -rf "$work/repo" "$work/origin" "$work/built" "$work/bot" "$work/ran"
  mkdir -p "$work/built" "$work/bot/home"
  git init --quiet --bare "$work/origin"
  git init --quiet -b main "$work/repo"
  cd "$work/repo"
  mkdir -p .github/workflows
  echo old > app.txt
  echo old > .github/workflows/tests.yml
  cp -R "$here" .github/feature-bot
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
  echo request | .github/feature-bot/run-claude.sh "$1" "$work/built" > "$work/log" 2>&1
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
check 'the answer is saved' has "$work/built/plan.json" 'Add meals'
check 'the request is passed on' test "$(cat "$SEEN.input")" = request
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
check 'the answer with a token is removed' test ! -e "$work/built/plan.json"
new_repo
export ANSWER=$ok
CHANGE='echo made-up-token > leaked.txt' check 'a token in a changed file fails' claude_fails build
check 'the answer beside it is removed' test ! -e "$work/built/build.json"
check 'the change with a token is removed' test ! -e "$work/built/change.patch"
new_repo
check 'changing nothing fails' claude_fails build
check 'changing nothing says so' has "$GITHUB_OUTPUT" 'failure=no_changes'
new_repo
CHANGE=': > .npmrc' check 'the empty files Claude Code leaves are not a change' claude_fails build
new_repo
CHANGE=': > .npmrc; : > app.txt' check 'emptying a file works' claude_run build
check 'the emptied file is collected' has "$work/built/change.patch" '-old'
check 'the empty files Claude Code leaves are not collected' lacks "$work/built/change.patch" .npmrc
new_repo
rm -f "$SEEN"
FAKE_NO_ISOLATION=1 check 'a computer without isolation fails' claude_fails build
check 'Claude never starts there' test ! -e "$SEEN"

# --- Code that Claude leaves behind does not run ---
export RAN="$work/ran" CHECKOUT="$work/repo"
patch="$work/built/change.patch"

new_repo
CHANGE='echo new > app.txt; echo "touch $RAN" >> .github/feature-bot/run-claude.sh' \
  check 'changing run-claude.sh works' claude_run build
check 'the change to it is collected' has "$patch" "+touch $RAN"
check 'the change to it does not run' test ! -e "$RAN"
check 'the original is untouched' cmp -s "$CHECKOUT/.github/feature-bot/run-claude.sh" "$here/run-claude.sh"

# Each of these runs a program when an ordinary Git command is used in the folder.
new_repo
CHANGE='echo new > app.txt
  printf "#!/bin/sh\ntouch %s\ncat\n" "$RAN" > "$SEEN.program"
  chmod +x "$SEEN.program"
  git config core.fsmonitor "$SEEN.program"
  git config core.hooksPath "$PWD/hooks"
  git config filter.bad.clean "$SEEN.program"
  git config diff.external "$SEEN.program"
  git config diff.bad.textconv "$SEEN.program"
  mkdir hooks
  cp "$SEEN.program" hooks/post-index-change
  cp "$SEEN.program" .git/hooks/post-index-change
  echo "* filter=bad diff=bad" > .gitattributes
  git init --quiet nested
  echo nested > nested/file.txt
  git -C nested add file.txt
  git -C nested commit --quiet -m nested
  git -C nested config core.fsmonitor "$SEEN.program"
  rm -f "$RAN"'
CHANGE=$CHANGE check 'changed Git settings work' claude_run build
check 'changed Git settings do not run' test ! -e "$RAN"
check 'the change beside them is collected' has "$patch" '+new'
check 'a repository inside becomes plain files' has "$patch" '+nested'
check 'Git settings are not collected' lacks "$patch" fsmonitor
( cd "$FEATURE_BOT_HOME/work" && cp -R "$CHECKOUT/.git" . && git config core.fsmonitor "$SEEN.program" && git add --all ) < /dev/null > /dev/null 2>&1 || true
check 'the same settings do run without protection' test -e "$RAN"
unset CHANGE

new_repo
printf 'a\r\n' > windows.txt
git add --all
git commit --quiet -m windows
GITHUB_SHA=$(git rev-parse HEAD)
CHANGE='echo "* text eol=lf" > .gitattributes; printf "b\r\n" > windows.txt' check 'changed attributes work' claude_run build
check 'changed attributes are ignored' has "$patch" $'+b\r'

check 'Git was watched' has "$work/git-saw-token" no
check 'Git never had the token' lacks "$work/git-saw-token" yes

# --- Opening the pull request ---
export REQUEST_ID=abc-123 RUN_ID=7-1 RUN_URL=https://example.com/run CONVERSATION='Please add meals, @someone'
export SERVER_CHECK=success WEB_CHECK=success BROWSER_CHECK=success
collect() {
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

# --- What each job may do ---
check 'no job with a secret runs project code' ruby "$here/test-workflows.rb" "$here/../workflows"

echo "All $passed checks passed."

if [[ ${GITHUB_ACTIONS:-} == true && $(uname) == Linux ]]; then
  PATH=${PATH#"$work/bin:"} "$here/test-isolation.sh"
else
  echo 'Skipped test-isolation.sh, which needs a temporary GitHub computer.'
fi
