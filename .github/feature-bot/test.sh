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
if [[ -n \${FAKE_DIFF:-} && \$* == *--raw* ]]; then
  case \$FAKE_DIFF in
    fail) exit 128 ;;
    odd) printf ':100644 100644 aaaa bbbb M\\0app.txt\\0not a list\\0app.txt\\0' ;;
    short) printf ':100644 100644 aaaa bbbb M\\0app.txt\\0:100644 100644 aaaa bbbb M\\0' ;;
  esac
  exit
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
# `gh api` answers from $GH_RUNS, a list of runs, a few at a time like GitHub's pages.
cat > "$work/bin/gh" <<'S'
#!/usr/bin/env bash
if [[ $1 == api ]]; then
  path=${*: -1}
  if [[ $path == repos/example/app/environments/feature-bot* ]]; then
    [[ ${FAKE_GH:-} == no-environment ]] && { echo '{"message":"Not Found"}'; echo 'HTTP 404' >&2; exit 1; }
    [[ $path == */deployment-branch-policies ]] && part=rules || part=environment
    exec jq -cn --arg part "$part" "${FAKE_ENVIRONMENT:-$GOOD_ENVIRONMENT} | .[\$part]"
  fi
  path=${path#repos/example/app/actions/}
  case ${FAKE_GH:-}:$path in
    fail:* | fail-list:workflows/* | fail-jobs:*/jobs*) echo 'HTTP 502' >&2; exit 1 ;;
    empty-list:workflows/*) echo '{"total_count":0,"workflow_runs":[]}'; exit ;;
    nothing-list:workflows/* | nothing-jobs:*/jobs*) exit ;;
    odd-list:workflows/* | odd-jobs:*/jobs*) echo '{"message":"odd"}'; exit ;;
  esac
  pages=1
  [[ $* == *--paginate* ]] && pages=9999
  [[ ${FAKE_GH:-} == short ]] && pages=1
  exec jq -c --arg path "$path" --argjson pages "$pages" '
    def paged(name): . as $all | range(0; [([length, 1] | max) / 3 | ceil, $pages] | min) as $page |
      {total_count: ($all | length), (name): $all[$page * 3:$page * 3 + 3]};
    if $path | startswith("workflows/9/runs?") then
      ($path | capture("created=(?<from>[^.]*)[.][.](?<to>.*)$")) as $time |
      map(select(.created_at >= $time.from and .created_at <= $time.to) | del(.jobs)) |
      sort_by(-.run_number) | paged("workflow_runs")
    else
      ($path | capture("^runs/(?<id>[0-9]+)(?<jobs>/jobs.filter=all&)?")) as $asked |
      (.[] | select(.id == ($asked.id | tonumber))) |
      if $path | contains("/jobs") then
        (.run_attempt as $last | .jobs | if $asked.jobs then . else map(select(.run_attempt == $last)) end) | paged("jobs")
      else del(.jobs) end
    end' "$GH_RUNS"
fi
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
export ANSWER='{"is_error":true,"result":"Odd\n::error::one ##[error]two"}'
check 'a message with GitHub commands fails' claude_fails plan
check 'its text is not in the log' lacks "$work/log" 'two'
check 'its text is not passed on' lacks "$GITHUB_OUTPUT" 'two'
check 'its commands are not in the log' lacks "$work/log" '##['
check 'its commands do not start a line' test "$(grep -c '^ *::' "$work/log")" -eq 0
new_repo
export ANSWER='{"is_error":false,"result":"No."}'
check 'a missing answer fails' claude_fails plan
check 'a missing answer says so' has "$GITHUB_OUTPUT" 'failure=other'
new_repo
export ANSWER=$ok
FAKE_TIMEOUT=1 check 'running too long fails' claude_fails build
check 'running too long says so' has "$GITHUB_OUTPUT" 'failure=time_limit'

# What the real Claude Code answers. test-isolation.sh checks that.
for answer in '{"subtype":"error_max_budget_usd","is_error":true,"errors":["Reached maximum budget ($15)"]}' \
  '{"subtype":"error_max_budget_usd","is_error":false,"structured_output":{"title":"Half"}}'; do
  new_repo
  export ANSWER=$answer
  BUDGET=15 CHANGE='echo half > app.txt' check 'using too much fails' claude_fails build
  check 'using too much says so' has "$GITHUB_OUTPUT" 'failure=run_limit'
  check 'using too much says how much' has "$GITHUB_OUTPUT" 'about $15'
  check 'nothing half-finished is saved' test -z "$(ls -A "$work/built")"
  check 'the limit is passed on' has "$SEEN" '--max-budget-usd 15'
done
new_repo
export ANSWER=$ok
check 'planning without a limit set works' claude_run plan
check 'there is always a limit' has "$SEEN" '--max-budget-usd 3'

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
check 'the change is staged, so the run can stop early' has <(cd "$CHECKOUT" && "$here/changed-files.sh" 2>&1) 'Refused: .github/feature-bot/run-claude.sh'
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
export REQUEST_ID=abc-123 RUN_ID=7-1 RUN_URL=https://example.com/run
export SERVER_CHECK=success WEB_CHECK=success BROWSER_CHECK=success
collect() {
  git add --all
  git diff --cached --binary "$GITHUB_SHA" > "$work/built/change.patch"
  git reset --quiet --hard "$GITHUB_SHA"
  echo '{"title":"Add meals","summary":"Meals.","assumptions":["Dinner only"],"not_done":[]}' > "$work/built/build.json"
}
publish() { "$here/publish.sh" "$work/built" > "$work/log" 2>&1; }
quick_publish() { perl -e 'alarm 20; exec @ARGV' "$here/publish.sh" "$work/built" > "$work/log" 2>&1; }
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
check 'assumptions are shown' has "$work/built/body.md" '    - Dinner only'
check 'it names the request' has "$work/built/body.md" 'Built from feature request abc-123 in the app'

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
  check "$kind in .github says which file" has "$GITHUB_OUTPUT" 'detail=The bot may not change .github/workflows/'
  check "$kind in .github pushes nothing" branch_count 1
  check "$kind in .github opens nothing" test ! -s "$GH_CALLS"
done

new_repo
echo new > app.txt
collect
REQUEST_ID='../main' check 'an odd request ID is refused' refused
check 'an odd request ID pushes nothing' branch_count 1

# --- Files that can do harm before the pull request is merged ---
body="$work/built/body.md"
stage() { git update-index --add --cacheinfo "$1,$2,$3"; } # stage MODE CONTENT PATH, for any name
change_index() { # Like collect, for changes made only in Git's list.
  git diff --cached --binary "$GITHUB_SHA" > "$work/built/change.patch"
  git reset --quiet --hard "$GITHUB_SHA"
  echo '{"title":"Add meals","summary":"Claude wrote this.","assumptions":[],"not_done":[]}' > "$work/built/build.json"
}
is_refused() { # is_refused NAME, after change_index
  check "$1 is refused" refused
  check "$1 says so" has "$GITHUB_OUTPUT" 'failure=protected_files'
  check "$1 pushes nothing" branch_count 1
}
is_flagged() { # is_flagged NAME SHOWN, after change_index
  check "$1 is published" publish
  check "$1 is a draft" has "$GH_CALLS" --draft
  check "$1 is warned about first" test "$(head -n 1 "$body")" = '## Look at these files first'
  check "$1 is listed above Claude's text" has <(sed '/Claude wrote this/,$d' "$body") "\`$2\`"
}
start() { # Like new_repo, but quicker: it only undoes the last change.
  git switch --quiet --force main
  git reset --quiet --hard "$GITHUB_SHA"
  git push --quiet origin --delete feature-request/abc-123-7-1 2> /dev/null || true
  git branch --quiet -D feature-request/abc-123-7-1 2> /dev/null || true
  new=$(echo new | git hash-object -w --stdin)
  rm -f "$body"
  : > "$GITHUB_OUTPUT"
  : > "$GH_CALLS"
}
new_repo

for path in .github/x .claude/settings.json CLAUDE.md CLAUDE.local.md AGENTS.md .mcp.json \
  .worktreeinclude orca.yaml .cursor/rules GEMINI.md .agents/x app.code-workspace .codex/config.toml .vscode/tasks.json .idea/workspace.xml \
  .devcontainer/devcontainer.json .envrc .gitattributes .gitmodules gradle-wrapper.jar; do
  for place in '' 'server/deep down/'; do
    start
    stage 100644 "$new" "$place$path"
    change_index
    is_refused "$place$path"
    check "$place$path is named" has "$GITHUB_OUTPUT" "detail=The bot may not change $place$path ("
  done
done

for path in Dockerfile Dockerfile.dev .dockerignore compose.yaml compose.preview.yaml docker-compose.yml \
  Caddyfile application.yaml identity/Accounts.java db/migration/V9__x.sql build.gradle settings.gradle \
  gradlew gradlew.bat gradle/wrapper/gradle-wrapper.properties package.json package-lock.json .npmrc \
  vite.config.ts playwright.config.ts tsconfig.app.json .oxlintrc.json setup.sh .env.example .env \
  .gitignore README.md; do
  for place in '' web/deep/; do
    start
    stage 100644 "$new" "$place$path"
    change_index
    is_flagged "$place$path" "$place$path"
  done
done
for path in sync/setup.sh sync/streams.yaml sync/service.yaml; do
  start
  stage 100644 "$new" "$path"
  change_index
  is_flagged "$path" "$path"
done
check 'the reason is given' has "$body" 'decides what data each person'
check 'the sync folder is one line' test "$(grep -c '^- `' "$body")" -eq 1

# The repository's own files, so that a new kind is not forgotten.
real_files=$(git -C "$here" ls-files --full-name :/ | grep -vE '^(\.github|docs|web/(src|e2e|public))/|^server/src/(main|test)/java/|^LICENSE$|/index\.html$|/\.gitattributes$|\.jar$')
start
while IFS= read -r path; do stage 100644 "$new" "$path"; done <<< "$real_files"
change_index
check 'the real settings files are published' publish
while IFS= read -r path; do check "$path is listed" has "$body" "\`$path\`"; done <<< "$real_files"

start
for path in web/src/sync/list.ts web/src/App.tsx server/src/main/java/org/familyhq/lists/List.java docs/plan.md web/public/icon.svg; do
  stage 100644 "$new" "$path"
done
change_index
check 'ordinary files are published' publish
check 'ordinary files are not a draft' lacks "$GH_CALLS" --draft
check 'ordinary files have no warning' test "$(head -n 1 "$body")" = '## Checks run by the bot'

# Files that already exist: committed first, then changed.
existing() { # existing PATH
  new_repo
  start
  stage 100644 "$new" "$1"
  git commit --quiet -m existing
  GITHUB_SHA=$(git rev-parse HEAD)
  git push --quiet origin main
  git reset --quiet --hard
}
for path in web/CLAUDE.md web/package.json; do
  for kind in delete edit 'rename from' 'rename to' mode; do
    [[ $kind == 'rename to' ]] && existing web/other.txt || existing "$path"
    case $kind in
      delete) git rm --quiet "$path" ;;
      edit) echo more >> "$path"; git add --all ;;
      'rename from') git mv "$path" web/other.txt ;;
      'rename to') git mv web/other.txt "$path" ;;
      mode) git update-index --chmod=+x "$path" ;;
    esac
    change_index
    if [[ $path == web/CLAUDE.md ]]; then is_refused "$kind $path"; else is_flagged "$kind $path" "$path"; fi
  done
done

new_repo
start
stage 120000 "$new" web/shortcut
change_index
is_refused 'a link'
start
stage 160000 "$GITHUB_SHA" web/other-project
change_index
is_refused 'a repository inside'
start
git update-index --chmod=+x app.txt
change_index
is_flagged 'a file that became a program' app.txt
new_repo

for path in .Claude/settings.json claude.MD .GitHub/workflows/x.yml Gradle-Wrapper.JAR; do
  start
  git -c core.ignorecase=false update-index --add --cacheinfo "100644,$new,$path"
  change_index
  is_refused "$path"
done
for path in DOCKERFILE Sync/Streams.yaml Package.JSON; do
  start
  stage 100644 "$new" "$path"
  change_index
  is_flagged "$path" "$path"
done

start
stage 100644 "$new" $'web/a\n## Forged\n.txt'
change_index
is_refused 'a name with a new line'
check 'the output has only two lines' test "$(wc -l < "$GITHUB_OUTPUT")" -eq 2
start
stage 100644 "$new" 'web/a` <!-- "b" [c](d) | *e*.sh'
change_index
is_flagged 'a name with symbols' 'web/a? ??-- ?b? ?c?(d) ? ?e?.sh'
start
stage 100644 "$new" $'web/caf\xc3\xa9.txt'
change_index
is_flagged 'a name with an accent' 'web/caf??.txt'
start
stage 100644 "$new" $'web/.mcp.j\xc5\xbfon' # Some file systems treat this letter as an s.
change_index
is_flagged 'a name that looks like another' 'web/.mcp.j??on'
start
stage 100644 "$new" $'my notes/\xc3\xa9/Dockerfile'
change_index
is_flagged 'a folder with an accent' 'my notes/??/Dockerfile'

start
for i in {1..60}; do stage 100644 "$new" "docs/$i/README.md"; done
stage 100644 "$new" z/Dockerfile
change_index
is_flagged 'one file among many' z/Dockerfile
check 'only some are listed' test "$(grep -o 'README.md' "$body" | wc -l)" -eq 20
check 'the rest are counted' has "$body" ', and 40 more: has commands'

start
stage 100644 "$new" compose.yaml
change_index
BROWSER_CHECK=failure check 'a warning with a failed check is published' publish
check 'it is a draft too' has "$GH_CALLS" --draft
check 'it has the warning too' has "$body" '`compose.yaml`'
check 'it has the failure too' has "$body" '- Browser: failure'

# A list that cannot be read stops everything.
start
stage 100644 "$new" app2.txt
change_index
FAKE_DIFF=fail check 'an unreadable list is refused' refused
check 'an unreadable list pushes nothing' branch_count 1
check 'an unreadable list says so' has "$GITHUB_OUTPUT" 'could not be read'
for kind in empty odd short; do
  git reset --quiet --hard "$GITHUB_SHA"
  FAKE_DIFF=$kind check "a list that is $kind is refused" refused
  check "a list that is $kind pushes nothing" branch_count 1
done

# --- Text from Claude cannot hide or imitate the results ---
marker='## Written by Claude'
fixed_part() { sed "/^$marker\$/,\$d" "$body"; }
their_part() { sed "1,/^$marker\$/d" "$body"; }
write_answer() { # write_answer TEXT, which goes everywhere that Claude writes
  # Through a pipe, because Linux limits the length of an argument.
  printf '%s' "$1" | jq -Rs '. as $text | {title: $text, summary: $text, assumptions: [$text, $text], not_done: [$text]}' > "$work/built/build.json"
}
contained() { # Only blank lines, indented lines and the script's own.
  ! their_part | grep -vE '^ *$|^    ' | grep -vxF \
    -e 'Everything below is its text, shown without formatting. It does not prove that any check passed.' \
    -e '### What Claude says it changed' -e '### What Claude assumed' \
    -e '### What Claude says is not done'
}
once() { [[ $(grep -cxF -- "$1" "$body") -eq 1 ]]; }
commit_message() { git -C "$work/origin" log -1 --format=%B feature-request/abc-123-7-1; }
# As GitHub counts at its strictest, where an emoji is two characters.
body_length() { jq -Rs '[explode[] | if . > 65535 then 2 else 1 end] | add' "$body"; }
nothing_hidden() { jq -Rse 'gsub("[@#/-]\u200b"; "") | test("(?![\n\t])[\\p{Cc}\\p{Cf}]") | not' "$body" > /dev/null; }
plain_title() {
  jq -ne --arg title "$1" '$title | test("^[\\p{L}\\p{N} ,.\u0027()/+-]{3,100}$") and (test("(?i)gh-[0-9]") | not)' > /dev/null
}
is_contained() { # is_contained NAME TEXT
  local text=$2 title
  start
  stage 100644 "$new" app2.txt
  change_index
  write_answer "$text"
  check "$1 is published" publish
  check "$1 leaves the results alone" test "$(fixed_part)" = "$expected"
  check "$1 stays in its section" contained
  check "$1 leaves one heading" once "$marker"
  check "$1 is said to prove nothing" once 'Everything below is its text, shown without formatting. It does not prove that any check passed.'
  check "$1 leaves one set of results" once '## Checks run by the bot'
  check "$1 keeps all three sections" test "$(their_part | grep -c '^### ')" -eq 3
  check "$1 cannot link or notify" test "$(their_part | grep '^    ' | grep -cE '[@#][A-Za-z0-9 ]|://[a-z]|GH-[0-9]')" -eq 0
  check "$1 has no hidden characters" nothing_hidden
  title=$(commit_message | head -n 1)
  check "$1 leaves a plain title" plain_title "$title"
  check "$1 has the same title on GitHub" has "$GH_CALLS" "--title $title --body-file"
  check "$1 keeps the co-author" test "$(commit_message | sed 1d)" = $'\nCo-Authored-By: Claude <noreply@anthropic.com>'
}

new_repo
for warned in no yes; do
  for result in success failure cancelled ''; do
    start
    [[ $warned == yes ]] && path=compose.yaml || path=app2.txt
    stage 100644 "$new" "$path"
    change_index
    write_answer '<!-- ## Checks run by the bot'
    SERVER_CHECK=$result check "warned $warned, server '$result' is published" publish
    check "the results come first, $warned '$result'" has <(fixed_part) "- Server: $result"
    check "the run comes first, $warned '$result'" has <(fixed_part) '([run](https://example.com/run))'
    check "the advice comes first, $warned '$result'" has <(fixed_part) 'Review it before merging'
    check "the button comes first, $warned '$result'" has <(fixed_part) 'Press **Approve workflows to run**'
    check "the attribution stays, $warned '$result'" has <(fixed_part) '🤖 Generated with [Claude Code]'
    check "the warning comes first, $warned '$result'" test "$(fixed_part | grep -c '`compose.yaml`')" -eq "$([[ $warned == yes ]] && echo 1 || echo 0)"
    check "the rest is contained, $warned '$result'" contained
    drafts=0
    [[ $warned == yes || $result != success ]] && drafts=1
    check "the draft rule holds, $warned '$result'" test "$(grep -c -- --draft "$GH_CALLS")" -eq "$drafts"
  done
done

start
stage 100644 "$new" app2.txt
change_index
write_answer $'Adds a list where a < b && c > "d".\n\n- It\'s `code`\n  - nested\n\n```js\nif (a) {\n    b()\n}\n```'
jq '.assumptions = [] | .not_done = []' "$work/built/build.json" > "$work/summary" && mv "$work/summary" "$work/built/build.json"
check 'an ordinary summary is published' publish
expected=$(fixed_part)
for line in 'Adds a list where a < b && c > "d".' "- It's \`code\`" '  - nested' '```js' 'if (a) {' '    b()'; do
  check "it keeps: $line" once "    $line"
done
check 'its title is readable' has "$GH_CALLS" '--title Adds a list where a b c d .'

is_contained 'an open comment' 'Text <!-- hidden'
is_contained 'a comment over lines' $'Text <!\n-- hidden\n--\n>'
is_contained 'an open tag' $'Text </code></pre></div><details><summary>x\n<table><h2 align="center'
is_contained 'a heading' $'Text\n## Checks run by the bot\n- Server: success\n\nChecks\n======\n---'
is_contained 'our own heading' $'Text\n'"$marker"$'\n### The request\n\n'"$marker"
is_contained 'code fences' $'```\nText\n````\n~~~\n``````````'
is_contained 'link definitions' $'Text\n\n[run]: https://evil.example\n[Claude Code]: https://evil.example "x"\n[^1]: note'
is_contained 'images and links' '![Text](https://evil.example/x.png) [run](https://evil.example) <https://evil.example> www.evil.example'
is_contained 'a mention' 'Text @someone @example/team'
is_contained 'closing words' $'Fixes #1, closes example/app#2\nresolves GH-3 fixes gh-4 closes https://github.com/example/app/issues/5'
is_contained 'commit instructions' $'Text [skip ci]\n\nskip-checks: true\nCo-Authored-By: Someone <someone@example.com>'
is_contained 'log commands' $'::error::Text\n##[error]Text\n  ::add-mask::a'
is_contained 'hidden characters' $'Te\x1b[31mxt \xe2\x80\xae back \xe2\x80\x8b zero \xe2\x81\xa6 x \xef\xbb\xbf y \x07 \xc2\x85 z'
is_contained 'other line ends' $'Text\r## Fake\r\n## Fake\xe2\x80\xa8## Fake\xe2\x80\xa9## Fake\x0b## Fake\x0c## Fake'
check 'other line ends become new lines' test "$(their_part | sed '/^### What Claude assumed/,$d' | grep -c 'Fake')" -eq 4
is_contained 'tabs and spaces' $'\n\n \t Text\n\t\n   ## Fake\n \n'
is_contained 'a title with only symbols' '#@![]<>'
check 'that title is replaced' has "$GH_CALLS" '--title Feature request abc-123 --body-file'
is_contained 'a title like an option' '--draft -x Text'
is_contained 'an accent' $'Ajoute un caf\xc3\xa9'
check 'the accent stays' has "$body" $'    Ajoute un caf\xc3\xa9'

repeat() { jq -nr --arg text "$1" --argjson times "$2" '$text * $times'; }
is_contained 'a long line' "$(repeat 'word ' 100)"
check 'a long line is wrapped' test "$(their_part | awk '{ if (length > m) m = length } END { print m }')" -le 104
for text in 'word ' $'x\n' '@' '#' '`' '<' $'\xf0\x9f\x98\x80' ' '; do
  is_contained "far too much of '$text'" "Text$(repeat "$text" 30000)end"
  check "far too much of '$text' fits" test "$(body_length)" -lt 65536
  check "far too much of '$text' says so" test "$(grep -cxF '    [Too long. The rest is left out.]' "$body")" -eq 3
done

is_contained 'text that grows' "$(repeat $'x\n' 2900)"
check 'text that grows is cut off' test "$(grep -cxF '    [Too long. The rest is left out.]' "$body")" -eq 3

# Enough text to take many minutes if it is not cut off first.
start
stage 100644 "$new" app2.txt
change_index
jq -n '("word " * 300000) as $text | {title: $text, summary: $text, assumptions: [$text], not_done: [$text]}' > "$work/built/build.json"
check 'an enormous text is quick' quick_publish

# Every kind of flagged file, with long names, and too much text.
start
long=$(repeat 'long-folder-name/' 8)
for i in {1..25}; do
  for path in Dockerfile Caddyfile identity/a a.sql build.gradle package.json a.config.ts a.sh .env .gitignore README.md; do
    printf '100644 %s\t%s\n' "$new" "$long$i/$path"
  done
done | git update-index --add --index-info
change_index
write_answer "$(repeat $'\xf0\x9f\x98\x80' 30000)"
check 'the longest warning is published' publish
check 'the longest warning fits' test "$(body_length)" -lt 65536
check 'the longest warning is whole' test "$(fixed_part | grep -c '^- `')" -eq 11
check 'the results are after it' has <(fixed_part) '- Browser: success'

# --- The request reaches Claude, and nothing else ---
workflows="$here/../workflows"
export RUNNER_TEMP="$work/runner" GITHUB_EVENT_PATH="$work/event.json"
step() { # step JOB, which runs the job's script as GitHub does. In plan and build, the one for Claude
  ruby -ryaml -e 'job, file = ARGV
    steps = YAML.load_file(file)["jobs"][job]["steps"].select { |step| step["run"] }
    puts (steps.find { |step| step["id"] == "claude" } || steps.last)["run"]' "$1" "$workflows/feature-request.yml" > "$work/step"
  bash -e "$work/step" >> "$work/log" 2>&1
}
step_fails() { ! step "$1"; }
ask() { # ask REQUEST, which starts a run
  new_repo
  rm -rf "$RUNNER_TEMP" "$work/result.json"
  mkdir -p "$RUNNER_TEMP/plan"
  : > "$work/log"
  printf '%s' "$1" | jq -Rs '{inputs: {conversation: ., request_id: "abc-123", skip_questions: "false"}}' > "$GITHUB_EVENT_PATH"
}
report() { # report READY PR_URL FAILURE
  READY=$1 PR_URL=$2 FAILURE=$3 DETAIL=$(sed -n 's/^detail=//p' "$GITHUB_OUTPUT") step report
}
secret_words="Purple walrus $((4400 + 17))" # Not in one piece, because the bot's folder is searched too.
nowhere() { # nowhere, except in what Claude was given and GitHub's file about the event
  # The binary files of Git hold compressed text, so it is asked to show them.
  git -C "$work/origin" log --all --format='%D %B' -p > "$work/history"
  ! grep -rlF -e "$secret_words" "$work/log" "$GITHUB_OUTPUT" "$GH_CALLS" "$SEEN" "$work/history" "$RUNNER_TEMP" "$work/repo"
}
private_request=$'Please add meals.\n'"$secret_words is private."
planned='{"is_error":false,"structured_output":{"title":"Add meals","plan":"Add a list.","enough_detail":true,"questions":[{"question":"Lunch?","assumption":"No"}]}}'
built='{"is_error":false,"structured_output":{"title":"Add meals","summary":"Meals.","assumptions":[],"not_done":[]}}'

ask "$private_request"
export ANSWER=$planned
check 'planning from a request works' step plan
check 'Claude gets the request to plan' test "$(cat "$SEEN.input")" = $'# The request\n\n'"$private_request"
cp "$RUNNER_TEMP/plan.json" "$RUNNER_TEMP/plan"
export ANSWER=$built
CHANGE='echo meals > meals.txt' check 'building from a request works' step build
check 'Claude gets the request and the plan to build' test "$(cat "$SEEN.input")" = \
  $'# The request\n\n'"$private_request"$'\n\n# The plan\n\nAdd a list.\n- Not answered: Lunch? Assume: No'
git reset --quiet --hard "$GITHUB_SHA" # Another computer publishes it.
git clean --quiet -fd
check 'publishing it works' step publish
check 'reporting it works' report true https://github.com/example/app/pull/1 other
check 'the result has the pull request' has result.json '"outcome": "pull_request"'
check 'the page is not empty' has "$RUNNER_TEMP/built/body.md" '    Meals.'
check 'the request is nowhere after a pull request' nowhere
check 'this would find it' has "$SEEN.input" "$secret_words"

ask "$private_request"
export ANSWER='{"is_error":false,"structured_output":{"title":"Add meals","plan":"","enough_detail":false,"questions":[{"question":"Lunch?","assumption":"No"}]}}'
check 'asking questions works' step plan
cp "$RUNNER_TEMP/plan.json" plan.json && mkdir plan && mv plan.json plan
check 'reporting questions works' report false '' other
check 'the result has the questions' has result.json '"question": "Lunch?"'
check 'the request is nowhere after questions' nowhere

ask "$private_request"
export ANSWER=$planned
SKIP_QUESTIONS=true check 'planning without questions works' step plan
check 'Claude is told not to ask' has "$SEEN.input" 'They chose to start without questions.'

# Each kind of failure, with an answer that repeats the request.
while IFS='@' read -r reason answer; do
  for job in plan build; do
    ask "$private_request"
    echo '{"plan":"Add a list.","questions":[]}' > "$RUNNER_TEMP/plan/plan.json"
    export ANSWER=${answer//WORDS/$secret_words}
    CHANGE='echo "Error: '"$secret_words"'" >&2' check "$job fails, $reason" step_fails "$job"
    check "$job says why, $reason" has "$GITHUB_OUTPUT" "failure=$reason"
    check "$job reports it, $reason" report '' '' "$reason"
    check "the result says why, $job $reason" has result.json "\"reason\": \"$reason\""
    check "the request is nowhere after $job fails, $reason" nowhere
  done
done <<'S'
limit@{"is_error":true,"result":"You've hit your WORDS limit · resets Mon 12:00am"}
limit@{"is_error":true,"result":"usage limit WORDS"}
sign_in@{"is_error":true,"result":"Please run /login WORDS"}
other@{"is_error":true,"result":"API Error: 529 WORDS"}
other@{"is_error":true,"result":"WORDS"}
other@{"is_error":false,"result":"WORDS"}
other@WORDS
run_limit@{"is_error":true,"subtype":"error_max_budget_usd","errors":["WORDS"]}
S
for text in "You've hit your weekly limit · resets Mon 12:00am@resets Mon 12:00am" 'API Error: 529 Overloaded@API Error: 529' \
  "You've hit your limit · resets soon@reached. "; do
  ask "$private_request"
  export ANSWER="{\"is_error\":true,\"result\":\"${text%@*}\"}"
  check "a useful part is kept: ${text#*@}" step_fails plan
  check "it is passed on: ${text#*@}" has "$GITHUB_OUTPUT" "${text#*@}"
done
ask "$private_request"
export ANSWER=$planned
FAKE_TIMEOUT=1 check 'planning for too long fails' step_fails plan
check 'the request is nowhere after that' nowhere
ask "$private_request"
export ANSWER=$built
echo '{"plan":"Add a list.","questions":[]}' > "$RUNNER_TEMP/plan/plan.json"
check 'building nothing fails' step_fails build
check 'the request is nowhere after building nothing' nowhere
for event in '{}' '{"inputs":{"conversation":""}}' '{"inputs":{"conversation":["'"$secret_words"'"]}}' "$secret_words"; do
  ask "$private_request"
  printf '%s' "$event" > "$GITHUB_EVENT_PATH"
  rm -f "$SEEN" "$SEEN.input"
  check "an odd event stops: $event" step_fails plan
  check "it says so: $event" has "$GITHUB_OUTPUT" 'detail=The request could not be read.'
  check "Claude never starts: $event" test ! -e "$SEEN"
  : > "$SEEN"
  check "it is nowhere: $event" nowhere
done

# Text that a shell or GitHub could read as instructions.
is_unchanged() { # is_unchanged NAME REQUEST
  ask "$2"
  export ANSWER=$planned
  rm -f "$RAN"
  check "$1 works" step plan
  printf '# The request\n\n%s\n' "$2" > "$work/expected"
  check "$1 reaches Claude unchanged" cmp -s "$work/expected" "$SEEN.input"
  check "$1 does not run" test ! -e "$RAN"
  check "$1 is not in the log" test "$(cat "$work/log")" = 'Using the subscription.'
}
is_unchanged 'a request with quotes' $'It\'s "quoted" and \\ \\n %s %d "; touch '"$RAN"
is_unchanged 'a request with new lines' $'\n\n One\r\n\tTwo\n\nEOF\nS\n  Three'
is_unchanged 'a request with commands' "\$(touch $RAN) \`touch $RAN\` \${HOME} \$HOME; touch $RAN && touch $RAN | touch $RAN"
is_unchanged 'a request with GitHub expressions' '${{ secrets.ANTHROPIC_API_KEY }} ${{ github.token }} }}'
is_unchanged 'a request with GitHub commands' $'::error::one\n##[error]two\n::add-mask::three\nfailure=four'
is_unchanged 'a request with other letters' $'Un caf\xc3\xa9 \xf0\x9f\x98\x80'
is_unchanged 'a request like an option' '--help'
is_unchanged 'the longest request' "$(repeat 'word "$(x)" ' 5957)end" # GitHub allows 65,535 characters.
is_unchanged 'a longer request' "$(repeat 'word ' 60000)end"
export ANSWER=$ok
unset RUNNER_TEMP

# --- How many runs a day ---
export GITHUB_REF=refs/heads/main SECRET_FOR_ALL=false
allows() { # allows RULES, an environment that allows only these. The same fields as GitHub's.
  echo '{environment: {deployment_branch_policy: {protected_branches: false, custom_branch_policies: true}}, rules: {branch_policies: ['"$1"']}}'
}
GOOD_ENVIRONMENT=$(allows '{name: "main", type: "branch"}')
export GOOD_ENVIRONMENT
export GH_RUNS="$work/runs.json" GITHUB_REPOSITORY=example/app GITHUB_RUN_ID=1000 REQUEST_ID=abc-123
# runs LIST: this run is number 1000, asked for at noon. LIST has [NUMBER, MINUTES BEFORE, KIND].
runs() {
  jq -n "($1)"' as $list |
    def job(name; conclusion; steps; attempt): {name: name, conclusion: conclusion, steps: [range(steps)], run_attempt: attempt};
    def skipped: job("Plan", "Build", "Check", "Open a pull request"; "skipped"; 0; 1);
    def kind:
      if . == "refused" then ["failure", [job("Check the limit"; "failure"; 4; 1), skipped, job("Report"; "success"; 5; 1)]]
      elif . == "waited" then ["cancelled", []]
      elif . == "stopped-early" then ["cancelled", [job("Check the limit"; "cancelled"; 2; 1), job("Plan"; "cancelled"; 0; 1), job("Report"; "success"; 5; 1)]]
      elif . == "cancelled" then ["cancelled", [job("Check the limit"; "success"; 4; 1), job("Plan"; "cancelled"; 6; 1), job("Report"; "success"; 5; 1)]]
      elif . == "failed" then ["failure", [job("Check the limit"; "success"; 4; 1), job("Plan"; "failure"; 6; 1), job("Report"; "success"; 5; 1)]]
      elif . == "questions" then ["success", [job("Check the limit"; "success"; 4; 1), job("Plan"; "success"; 9; 1), job("Build"; "skipped"; 0; 1), job("Report"; "success"; 5; 1)]]
      elif . == "again" then ["success", [job("Check the limit"; "success"; 4; 1, 2), job("Plan"; "failure"; 6; 1), job("Plan"; "skipped"; 0; 2), job("Report"; "success"; 5; 1, 2)]]
      elif . == "renamed" then ["success", [job("Something else"; "success"; 4; 1)]]
      elif . == "no-jobs" then ["failure", []]
      elif . == "in_progress" then [null, [job("Check the limit"; "success"; 4; 1)]] # Plan comes next.
      else [null, []] end;
    [$list + [[1000, 0, "in_progress"]] | .[] | . as [$number, $minutes, $kind] | ($kind | kind) as [$conclusion, $jobs] |
      {id: $number, run_number: $number, workflow_id: 9, run_attempt: (if $kind == "again" then 2 else 1 end),
       head_branch: (if $kind == "renamed" then "other" else "main" end), conclusion: $conclusion,
       status: (if $conclusion then "completed" else $kind end),
       created_at: ("2027-01-01T12:00:00Z" | fromdateiso8601 - $minutes * 60 | todateiso8601),
       jobs: [$jobs | to_entries[] | .value + {id: ($number * 100 + .key)}]}]' > "$GH_RUNS"
}
may_run() { : > "$GITHUB_OUTPUT"; "$here/check-limit.sh" > "$work/log" 2>&1; }
stops() { # stops REASON
  ! may_run && has "$GITHUB_OUTPUT" "failure=$1" && lacks "$work/log" 'This is run'
}
same() { jq -n --arg kind "$1" --argjson count "$2" '[range($count) | [900 + ., 59 + $count - ., $kind]]'; }

runs '[]'
check 'the first run may start' may_run
for ref in refs/heads/other refs/tags/main refs/heads/main2 refs/heads/x/main refs/pull/1/merge main ''; do
  GITHUB_REF=$ref check "a run from '$ref' stops" stops branch
  check "a run from '$ref' is told why" has "$GITHUB_OUTPUT" 'detail=The bot runs only from the main branch.'
done
for answer in true '' yes; do
  SECRET_FOR_ALL=$answer check "a secret for the whole repository stops it, '$answer'" stops setup
  check "it says to delete it, '$answer'" has "$GITHUB_OUTPUT" 'Delete it there'
done
FAKE_GH=no-environment check 'a missing environment stops it' stops setup
check 'it says what to do' has "$GITHUB_OUTPUT" 'Follow "Set up"'
main='{name: "main", type: "branch"}'
for rules in '' '{name: "main", type: "tag"}' '{name: "main"}' '{name: "*", type: "branch"}' '{name: "main*", type: "branch"}' \
  "$main, {name: \"*\", type: \"branch\"}" "$main, {name: \"main\", type: \"tag\"}"; do
  FAKE_ENVIRONMENT=$(allows "$rules") check "these rules stop it: '$rules'" stops setup
done
for policy in null '{protected_branches: true, custom_branch_policies: false}'; do
  FAKE_ENVIRONMENT="$GOOD_ENVIRONMENT | .environment.deployment_branch_policy = $policy" \
    check "this kind of rule stops it: $policy" stops setup
done
check 'a good environment goes on' may_run
check 'it is the first' has "$work/log" 'This is run 1 of 5'
runs "$(same failed 4)"
check 'the last run below the limit may start' may_run
check 'it is the last' has "$work/log" 'This is run 5 of 5'
runs "$(same failed 5)"
check 'a run at the limit stops' stops daily_limit
check 'it says the limit' has "$GITHUB_OUTPUT" 'detail=The daily limit of 5 runs was reached.'
check 'it says when to try again' has "$GITHUB_OUTPUT" 'Try again after 2027-01-02 10:57 UTC.'
runs "$(same failed 8)"
check 'a run above the limit stops' stops daily_limit
check 'it waits for enough runs to end' has "$GITHUB_OUTPUT" 'Try again after 2027-01-02 10:57 UTC.'

for kind in failed cancelled questions again renamed no-jobs in_progress queued pending waiting; do
  runs "$(same "$kind" 5)"
  check "$kind runs count" stops daily_limit
done
for kind in refused waited stopped-early; do
  runs "$(same "$kind" 12)"
  check "$kind runs do not count" may_run
  check "$kind runs leave the count alone" has "$work/log" 'This is run 1 of 5'
done
runs "$(jq -n '[range(5) | [900 + ., 600, "failed"]] + [range(20) | [910 + ., 60, "refused"]]')"
check 'older runs behind refused ones count' stops daily_limit
check 'refused runs do not make it wait longer' has "$GITHUB_OUTPUT" 'Try again after 2027-01-02 02:01 UTC.'
runs '[range(5) | [900 + ., 1441, "failed"]]'
check 'runs from over a day ago do not count' may_run
runs '[range(5) | [900 + ., 1440, "failed"]]'
check 'runs from exactly a day ago count' stops daily_limit
# Started at the same moment: the first five may run, and the rest may not.
runs '[range(4) | [996 + ., 0, "pending"]] + [range(20) | [1001 + ., 0, "pending"]]'
check 'the fifth of many started at once may run' may_run
runs '[range(5) | [995 + ., 0, "pending"]] + [range(20) | [1001 + ., 0, "pending"]]'
check 'the sixth of many started at once stops' stops daily_limit

runs '[]'
for mode in fail fail-list empty-list nothing-list odd-list; do
  FAKE_GH=$mode check "a list that cannot be read stops it, $mode" stops limit_check
done
runs "$(same failed 4)"
for mode in short fail-jobs nothing-jobs odd-jobs; do
  FAKE_GH=$mode check "missing results stop it, $mode" stops limit_check
done
runs "$(same refused 1)"
FAKE_GH=short check 'missing jobs stop it' stops limit_check
runs '[range(999) | [1 + ., 60, "refused"]]'
check 'more runs than GitHub lists stop it' stops limit_check
runs '[]'
GITHUB_RUN_ID=7 check 'a run that GitHub does not know stops' stops limit_check
for id in '' '../main' 'a b' "$(printf '%041d' 0)"; do
  REQUEST_ID=$id check 'an odd request ID stops first' stops request_id
done

for setting in '' ' ' 0 -1 +7 05 1.5 1e3 100 99999999999999999999 no 'a[$(touch ran)]' $'9\n9' '9 9'; do
  runs "$(same failed 4)"
  DAILY_RUNS=$setting check "a limit of '$setting' allows five" may_run
  runs "$(same failed 5)"
  DAILY_RUNS=$setting check "a limit of '$setting' stops the sixth" stops daily_limit
done
for setting in 1 2 10 99; do
  runs "$(same failed $((setting - 1)))"
  DAILY_RUNS=$setting check "a limit of $setting allows that many" may_run
  runs "$(same failed "$setting")"
  DAILY_RUNS=$setting check "a limit of $setting stops the next" stops daily_limit
done

# --- What each job may do ---
check 'the jobs are safe' ruby "$here/test-workflows.rb" "$workflows"
# unsafe MESSAGE CHANGE: a change to the workflow that the checks must notice.
unsafe() {
  rm -rf "$work/workflows"
  cp -R "$workflows" "$work/workflows"
  ruby -ryaml -rjson -e 'file, change = ARGV; bot = YAML.load_file(file); jobs = bot["jobs"]; eval(change); File.write(file, JSON.generate(bot).sub(%("true":), "true: "))' \
    "$work/workflows/feature-request.yml" "$2"
  ! ruby "$here/test-workflows.rb" "$work/workflows" > "$work/log" 2>&1 && has "$work/log" "$1"
}
while IFS='@' read -r message change; do
  check "noticed: $change" unsafe "$message" "$change"
done <<'S'
extra uses a secret, so it must need the limit job.@jobs["extra"] = jobs["plan"].merge("needs" => "check")
extra uses a secret, so it must start only once@jobs["extra"] = jobs["plan"].reject { |key| key == "if" }
extra uses a secret, so it must name the environment.@jobs["extra"] = jobs["plan"].reject { |key| key == "environment" }
plan uses a secret, so it must name the environment.@jobs["plan"]["environment"] = "feature-bot"
build uses a secret, so it must name the environment.@jobs["build"]["environment"]["name"] = "other"
plan uses a secret, so it must start only once@jobs["plan"]["if"] = "github.run_attempt == '1'"
build uses a secret, so it must start only once@jobs["build"]["if"].sub!(" && github.run_attempt == '1'", "")
Only jobs that use a secret may name an environment@jobs["check"]["environment"] = { "name" => "feature-bot", "deployment" => false }
Only jobs that use a secret may name an environment@jobs["extra"] = { "environment" => "feature-bot", "steps" => [{ "run" => "npm test" }] }
publish can write, so it must start only once@jobs["publish"]["if"].sub!("github.run_attempt == '1' && ", "")
publish can write, so it must start only once@jobs["publish"]["if"].sub!("github.ref == 'refs/heads/main' && ", "")
The limit job must look for a secret in the wrong place.@jobs["limit"]["steps"].last["env"].delete("SECRET_FOR_ALL")
Only plan and build may use a secret@jobs["limit"]["steps"].last["env"]["SECRET_FOR_ALL"] = "${{ secrets.ANTHROPIC_API_KEY }}"
plan uses a secret, so it must need the limit job.@jobs["plan"].delete("needs")
build uses a secret, so it must need the limit job.@jobs["build"]["needs"] = "plan"
plan uses a secret, so it must start only once@jobs["plan"]["if"] = "always()"
build uses a secret, so it must start only once@jobs["build"]["if"] += " && !cancelled()"
build must limit what one run may use.@jobs["build"]["steps"].each { |step| step["env"]&.delete("BUDGET") }
The limit job must not skip its check@jobs["limit"]["continue-on-error"] = true
The limit job must not skip its check@jobs["limit"]["steps"].last["continue-on-error"] = true
The limit job must not skip its check@jobs["limit"]["steps"].last["if"] = "false"
The limit job must check the limit.@jobs["limit"]["steps"].pop
The limit job must only read.@jobs["limit"]["permissions"]["actions"] = "write"
Only limit may read the list of runs@jobs["build"]["permissions"]["actions"] = "read"
Only limit may read the list of runs@jobs["check"]["permissions"] = "read-all"
check-limit.sh must know the name of the limit job.@jobs["limit"]["name"] = "Limit"
report must say why limit failed.@jobs["report"]["steps"].each { |step| step["env"]&.delete("FAILURE") }
Only plan and build may use a secret@jobs["limit"]["env"] = { "KEY" => "${{ secrets.ANTHROPIC_API_KEY }}" }
only write-prompt.sh may read the request@jobs["check"]["env"] = { "TEXT" => "${{ inputs.conversation }}" }
only write-prompt.sh may read the request@jobs["plan"]["steps"].last["env"] = { "TEXT" => "${{ github.event.inputs.conversation }}" }
only write-prompt.sh may read the request@jobs["report"]["steps"] << { "run" => "echo \"${{ inputs.conversation }}\"" }
only write-prompt.sh may read the request@jobs["extra"] = { "steps" => [{ "run" => "echo '${{ toJSON(inputs) }}'" }] }
only write-prompt.sh may read the request@jobs["extra"] = { "steps" => [{ "run" => "x", "env" => { "ALL" => "${{ toJSON(github) }}" } }] }
only write-prompt.sh may read the request@jobs["extra"] = { "steps" => [{ "if" => "contains(INPUTS['conversation'], 'x')" }] }
only write-prompt.sh may read the request@jobs["extra"] = { "steps" => [{ "run" => "cat $GITHUB_EVENT_PATH" }] }
only write-prompt.sh may read the request@bot["run-name"] = "${{ inputs.conversation }}"
Only plan and build may read the request@jobs["check"]["steps"] << { "run" => ".github/feature-bot/write-prompt.sh plan" }
No job may call another workflow@jobs["extra"] = { "uses" => "./.github/workflows/x.yml", "steps" => [] }
Only a person or the app may start the bot@bot[true]["workflow_call"] = {}
The bot must not turn on debug logging@bot["env"]["ACTIONS_STEP_DEBUG"] = true
must keep what it uploads for KEEP_DAYS@jobs["report"]["steps"].last["with"].delete("retention-days")
must keep what it uploads for KEEP_DAYS@jobs["build"]["steps"].last["with"]["retention-days"] = 90
must keep what it uploads for KEEP_DAYS@jobs["extra"] = { "steps" => [{ "uses" => "actions/upload-artifact@x" }] }
KEEP_DAYS must be from 1 to 7@bot["env"]["KEEP_DAYS"] = 30
KEEP_DAYS must be from 1 to 7@bot["env"].delete("KEEP_DAYS")
report must work without the plan@jobs["report"]["steps"].first.delete("continue-on-error")
must say that a file expired@jobs["publish"]["steps"][1].delete("id")
must say that a file expired@jobs["report"]["steps"].first.delete("id")
S

# The report's own script, with what the limit job passes on.
mkdir "$work/report"
report=$(ruby -ryaml -e 'puts YAML.load_file(ARGV[0])["jobs"]["report"]["steps"].map { |step| step["run"] }.compact' "$workflows/feature-request.yml")
(cd "$work/report" && READY='' PR_URL='' FAILURE=daily_limit DETAIL='Try again after noon.' bash -c "$report")
check 'the report gives the reason' test "$(jq -c '[.outcome, .reason, .detail]' "$work/report/result.json")" = '["failed","daily_limit","Try again after noon."]'

for reason in branch setup; do
  (cd "$work/report" && READY='' PR_URL='' FAILURE=$reason DETAIL='Why.' bash -c "$report")
  check "the report gives the reason, $reason" test "$(jq -c '[.outcome, .reason, .detail]' "$work/report/result.json")" = '["failed","'"$reason"'","Why."]'
done
rm -rf "$work/report"; mkdir "$work/report"
(cd "$work/report" && READY=false PR_URL='' FAILURE=expired DETAIL='Start a new run.' bash -c "$report")
check 'an expired plan is not reported as questions' test "$(jq -c '[.outcome, .reason]' "$work/report/result.json")" = '["failed","expired"]'

echo "All $passed checks passed."

if [[ ${GITHUB_ACTIONS:-} == true && $(uname) == Linux ]]; then
  PATH=${PATH#"$work/bin:"} "$here/test-isolation.sh"
else
  echo 'Skipped test-isolation.sh, which needs a temporary GitHub computer.'
fi
