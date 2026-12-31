#!/usr/bin/env bash
# Prepares a temporary GitHub computer for run-claude.sh. Only for those: it adds a user and
# changes system settings. Runs before the Claude token is used, and runs no project code.
set -euo pipefail

version=2.1.358
arch=x64
[[ $(uname -m) == aarch64 ]] && arch=arm64

# The user that Claude and its commands run as. It has no sudo and no Docker. It owns the
# two folders inside, but not the outer one, so it cannot swap them for something else.
sudo useradd --system --user-group --no-create-home --home-dir /srv/feature-bot/home --shell /bin/bash feature-bot
sudo install -d /srv/feature-bot
sudo install -d -o feature-bot -g feature-bot -m 700 /srv/feature-bot/home /srv/feature-bot/home/.gradle /srv/feature-bot/home/.npm

# Straight from the package that holds the program, so that no install script runs.
folder=$(mktemp -d)
npm install --silent --no-audit --no-fund --ignore-scripts --prefix "$folder" "@anthropic-ai/claude-code-linux-$arch@$version"
sudo install "$folder/node_modules/@anthropic-ai/claude-code-linux-$arch/claude" /usr/local/bin/claude
rm -rf "$folder"

# Claude Code uses these to hide its own process, which holds the token, from the commands
# it runs. Ubuntu blocks that for ordinary users by default.
sudo apt-get update -qq
sudo DEBIAN_FRONTEND=noninteractive apt-get install -y -qq --no-install-recommends bubblewrap socat > /dev/null
if [[ -f /proc/sys/kernel/apparmor_restrict_unprivileged_userns ]]; then
  sudo sysctl -qw kernel.apparmor_restrict_unprivileged_userns=0
fi
