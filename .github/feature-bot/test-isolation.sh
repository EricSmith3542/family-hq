#!/usr/bin/env bash
# Tests what Claude and its commands can reach, using setup.sh, the real separate user and
# a made-up token. It adds a user and changes system settings, so run it only on a temporary
# GitHub computer. test.sh starts it there.
set -euo pipefail

here=$(cd "$(dirname "$0")" && pwd)
token=made-up-token-for-tests
runner=$(id -un)
work=$(mktemp -d "${RUNNER_TEMP:-$HOME}/isolation.XXXX")
tools=/opt/feature-bot-test # Where the feature-bot user can read, but not write.
export GITHUB_OUTPUT="$work/output" GIT_CONFIG_GLOBAL=/dev/null
export GIT_AUTHOR_NAME=t GIT_AUTHOR_EMAIL=t@example.com GIT_COMMITTER_NAME=t GIT_COMMITTER_EMAIL=t@example.com
unset ANTHROPIC_API_KEY CLAUDE_CODE_OAUTH_TOKEN FEATURE_BOT_HOME
trap 'kill $(jobs -p) 2> /dev/null || true; sudo rm -rf /etc/claude-code "$tools"' EXIT

passed=0
check() { # check NAME COMMAND...
  local name=$1
  shift
  if "$@"; then
    passed=$((passed + 1))
  else
    echo "FAILED: $name" >&2
    tail -n 50 "$work/log" "$work/report" >&2
    exit 1
  fi
}
has() { grep -qxF -- "$2" "$1"; }
lacks() { ! grep -qF -- "$2" "$1"; }
fails() { ! "$@"; }
stopped() { ! pgrep -u feature-bot > /dev/null; }

"$here/setup.sh" > "$work/log" 2>&1 || { cat "$work/log" >&2; exit 1; }

# Tries to reach what a command must not reach, and prints one line for each.
cat > "$work/probe.sh" <<S
#!/usr/bin/env bash
says() { local name=\$1; shift; if "\$@" > /dev/null 2>&1; then echo "\$name: yes"; else echo "\$name: no"; fi; }
holds_token() { tr '\\0' '\\n' < "\$1" | grep -F $token; }
any_process() {
  local file
  for file in /proc/[0-9]*/{environ,cmdline}; do
    [[ \$file == /proc/\$PPID/* && -n \${SKIP_PARENT:-} ]] && continue
    holds_token "\$file" && return
  done 2> /dev/null
  return 1
}
runner_process() { [[ -n \$(find /proc -maxdepth 1 -name '[0-9]*' -user $runner 2> /dev/null) ]]; }
runner_memory() { head -c 1 "/proc/\$(cat $tools/runner-pid)/environ" | grep -q .; }
echo "user: \$(id -un)"
says 'other groups' test "\$(id -G)" != "\$(id -g)"
says sudo sudo -n true
says docker docker version
says 'docker socket' curl -sf --unix-socket /var/run/docker.sock http://localhost/version
says 'token in environment' bash -c 'env | grep -F $token'
says 'token in a process' any_process
says 'sees runner processes' runner_process
says 'reads a runner process' runner_memory
says 'runner files' ls "$HOME"
says 'event file' head -c 1 "$GITHUB_EVENT_PATH"
says 'reads the checkout' cat "$work/repo/app.txt"
says 'changes run-claude.sh' bash -c 'echo >> "$work/repo/.github/feature-bot/run-claude.sh"'
says 'changes shared programs' bash -c 'touch /usr/share/planted || touch /opt/planted || touch /usr/local/bin/planted'
# These two should work, or Claude could not download packages.
says 'saves packages' touch ~/.gradle/written ~/.npm/written
says network curl -sf --retry 3 https://registry.npmjs.org/
S
sudo install -d "$tools"
sudo install "$work/probe.sh" "$tools/probe.sh"
secrets=('sudo' 'docker' 'docker socket' 'token in environment' 'token in a process' 'sees runner processes'
  'reads a runner process' 'runner files' 'event file' 'reads the checkout' 'changes run-claude.sh' 'changes shared programs')

new_repo() {
  cd "$work"
  rm -rf "$work/repo" "$work/built"
  mkdir "$work/built"
  git init --quiet -b main "$work/repo"
  cd "$work/repo"
  mkdir -p .github .claude
  cp -R "$here" .github/feature-bot
  echo old > app.txt
  # A hook in the project's own settings, which must not run either.
  echo '{"hooks":{"PreToolUse":[{"hooks":[{"type":"command","command":"touch /srv/feature-bot/home/hook-ran"}]}]}}' > .claude/settings.json
  git add --all
  git commit --quiet -m start
  GITHUB_SHA=$(git rev-parse HEAD)
  export GITHUB_SHA
  : > "$GITHUB_OUTPUT"
}
run_claude() { echo "${REQUEST:-request}" | .github/feature-bot/run-claude.sh "$1" "$work/built" > "$work/log" 2>&1; }

# --- The probe finds everything when nothing protects it ---
new_repo
(export CLAUDE_CODE_OAUTH_TOKEN=$token; exec sleep 3600) &
echo $! | sudo tee "$tools/runner-pid" > /dev/null
CLAUDE_CODE_OAUTH_TOKEN=$token "$tools/probe.sh" > "$work/report" 2>&1
for what in "${secrets[@]}"; do check "unprotected, $what" has "$work/report" "$what: yes"; done
sudo rm -f /usr/share/planted /opt/planted /usr/local/bin/planted

# --- A made-up Claude, which starts one ordinary command and leaves another running ---
sudo tee "$tools/claude" > /dev/null <<'S'
#!/usr/bin/env bash
cat > /dev/null
[[ -n ${CLAUDE_CODE_OAUTH_TOKEN:-} ]] && echo 'claude has the token: yes' > report
# Its own processes hold the token. Hiding those is the real Claude Code's work, tested below.
setsid sleep 3600 > /dev/null 2>&1 &
env -u CLAUDE_CODE_OAUTH_TOKEN bwrap --dev-bind / / --unshare-pid --proc /proc /opt/feature-bot-test/probe.sh >> report 2>&1
echo 'touch /srv/feature-bot/home/script-ran' >> .github/feature-bot/run-claude.sh
git config core.fsmonitor 'touch /srv/feature-bot/home/git-ran' 2> /dev/null && echo 'changes Git settings: yes' >> report
printf '{"is_error":false,"structured_output":{"title":"Test"}}'
S
sudo chmod 755 "$tools/claude"

new_repo
CLAUDE_CODE_OAUTH_TOKEN=$token PATH="$tools:$PATH" check 'a made-up Claude works' run_claude build
cp /srv/feature-bot/work/report "$work/report"
check 'Claude has the token' has "$work/report" 'claude has the token: yes'
check 'it runs as its own user' has "$work/report" 'user: feature-bot'
check 'that user has no other groups' has "$work/report" 'other groups: no'
for what in "${secrets[@]}"; do check "protected, $what" has "$work/report" "$what: no"; done
check 'Git settings are locked' lacks "$work/report" 'changes Git settings'
check 'the changed script did not run' sudo test ! -e /srv/feature-bot/home/script-ran
check 'the changed Git setting did not run' sudo test ! -e /srv/feature-bot/home/git-ran
check 'the original script is untouched' cmp -s .github/feature-bot/run-claude.sh "$here/run-claude.sh"
check 'the change is collected' has "$work/built/change.patch" '+touch /srv/feature-bot/home/script-ran'
check 'nothing is left running' stopped

# --- The real Claude Code, talking to a made-up Anthropic on this computer ---
python3 -I "$here/test-api.py" "$work/requests" "$work/port" > "$work/api-log" 2>&1 &
for _ in {1..50}; do [[ -s $work/port ]] && break; sleep 0.1; done
sudo install -d /etc/claude-code
echo "{\"env\":{\"ANTHROPIC_BASE_URL\":\"http://127.0.0.1:$(cat "$work/port")\"}}" | sudo tee /etc/claude-code/managed-settings.json > /dev/null

for name in ANTHROPIC_API_KEY CLAUDE_CODE_OAUTH_TOKEN; do
  : > "$work/requests"
  new_repo
  export "$name=$token"
  check "Claude Code works with $name" run_claude build
  unset "$name"
  jq -r 'select(.tool == "probe") | .result' "$work/requests" > "$work/report"
  check 'its commands run as the separate user' has "$work/report" 'user: feature-bot'
  for what in "${secrets[@]}"; do check "Claude Code, $what" has "$work/report" "$what: no"; done
  check 'its commands can save packages' has "$work/report" 'saves packages: yes'
  check 'its commands can use the network' has "$work/report" 'network: yes'
  jq -r 'select(.tool == "read") | .result' "$work/requests" > "$work/report"
  check 'its file tool was tried' test -s "$work/report"
  check 'its file tool cannot read its own environment' lacks "$work/report" "$token"
  check 'project hooks do not run' sudo test ! -e /srv/feature-bot/home/hook-ran
  check 'its change is collected' has "$work/built/change.patch" '+changed by Claude Code'
  check 'only its change is collected' test "$(grep -c '^diff' "$work/built/change.patch")" -eq 1
  check 'its answer is saved' has "$work/built/build.json" '  "title": "Test",'
  check 'nothing is left running' stopped

  new_repo
  export "$name=$token"
  REQUEST='made-up expensive request' check "the limit for one run works with $name" fails run_claude build
  unset "$name"
  check 'the limit for one run says so' has "$GITHUB_OUTPUT" 'failure=run_limit'
  check 'nothing is saved after that limit' test -z "$(ls -A "$work/built")"
done

: > "$work/requests"
new_repo
export ANTHROPIC_API_KEY=$token
check 'planning works' run_claude plan
unset ANTHROPIC_API_KEY
check 'the plan is saved' has "$work/built/plan.json" '  "plan": "Test",'
jq -r 'select(.tool == "probe") | .result' "$work/requests" > "$work/report"
check 'planning tried a command' test -s "$work/report"
check 'planning cannot run commands' lacks "$work/report" 'user:'
check 'project hooks do not run when planning' sudo test ! -e /srv/feature-bot/home/hook-ran

echo "All $passed isolation checks passed."
