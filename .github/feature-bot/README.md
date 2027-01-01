# Feature request bot

Turns a feature request into a pull request, using Claude. The app will start it. Until
then, start it by hand.

1. **Plan.** Claude reads the code. If it needs to know more, the run ends with questions.
2. **Build.** Claude makes the change. It has no Docker, so it cannot run the database or
   browser tests itself.
3. **Check.** Another computer runs the server, web and browser checks on the change.
4. **Open a pull request.** It is a draft if any check failed or did not finish, or if it
   changes a file that [needs a closer look](#before-you-run-a-branch).

**What Claude writes is public.** The request is not published, but it can still leak, so never
put anything private in it. See [What is public](#what-is-public).

## It never merges

- The jobs that run Claude can only read from GitHub.
- `publish.sh`, a fixed script, opens the pull request. It has no way to merge, and refuses
  any change to `.github/`.
- Tests on the pull request wait until someone presses **Approve workflows to run**, and
  the "Protect main" rules require them.

Keep all three when changing the bot, and leave auto-merge off for the repository.

## What is public

Anyone signed in to GitHub can see these, and some need no account:

| What | Where | For how long |
|---|---|---|
| The title, plan, questions and suggested answers from Claude | The files `plan` and `result` of the run | 7 days |
| Claude's change and its description | The file `built` of the run | 7 days |
| The same change and description, the request ID, and the results of the checks | The pull request, its branch and its commit | Until someone deletes them. A pull request cannot be deleted, only closed |
| The request ID, the output of the checks, and why a run stopped | The run and its logs | 90 days, unless you [change it](#keep-logs-for-less-time) |

**Not published:** the request, and the answers someone gave to questions. The request ID is, so
do not put a name in it.

**What can still leak:**

- Claude has read the request, and could repeat a part of it in any of the places above. It is
  told to leave out personal details, but nothing can guarantee that.
- **Never turn on debug logging** for this workflow, or choose it when running an old run again.
  GitHub's
  [diagnostic log](https://docs.github.com/en/actions/how-tos/monitor-workflows/enable-debug-logging)
  contains the whole request, and anyone who can read the logs can download it. Only people who
  can change or run workflows here can turn it on.
- GitHub gives the request to the computer of every job. The check job runs code that Claude
  wrote, which could read it there and print it.
- GitHub and Anthropic receive the request, and so does any GitHub app or webhook on this
  repository that is told about started workflows.

**So the form in the app must show "This will be public" next to its Send button,** and say what
that means: "Your words are not published, but the feature, the plan and any questions made from
them are. Leave out names, health, money, addresses and anything else private."

### Keep logs for less time

A repository admin can do this. It also applies to the runs themselves, to checks and to the logs
of every other workflow here, and only to new ones:

1. On GitHub, open the repository's **Settings**, then **Actions** > **General**.
2. Under **Check, workflow run, status, artifact and log retention**, enter 1 to 90 days.
3. Choose **Save**.

[GitHub's own steps](https://docs.github.com/en/repositories/managing-your-repositorys-settings-and-features/enabling-features-for-your-repository/managing-github-actions-settings-for-a-repository#setting-the-check-workflow-run-status-artifact-and-log-retention-period-for-a-repository)
have more. Files from a run are kept for `KEEP_DAYS` in `feature-request.yml`, but never longer
than this setting.

## Before you run a branch

**Read the diff before running the bot's branch, including as a preview.** Starting, building
or testing it runs its code on your computer, and opening it can too. Nothing has to be
merged first.

`changed-files.sh` has the full lists, and checks the files that really changed:

- **Refused, so no pull request is opened:** `.github/`, files that Claude Code and other AI
  tools load, editor settings, `.gitattributes`, `.gitmodules`, `.jar` files, links to other
  places, and names with hidden characters.
- **Listed at the top of the pull request, which is then always a draft:** Docker, Caddy,
  sync, sign-in, server settings, database, build, package and test settings, scripts, `.env`
  files, `.gitignore`, README files, programs, and names with unusual letters.

Next come the results of the checks, taken from GitHub. Text from Claude
is always below them, under its own heading and without formatting, so it cannot hide or
imitate them. **This does not prove the results are true.** The checks run code that Claude
wrote, so a harmful change could make its own checks pass. It cannot affect later
test runs through GitHub's caches, because the bot has no access to them (`cache-mode: none`).

No list can cover everything: the app's ordinary code and tests also run on your computer.

## Who can read the Claude token

**Protected:** the commands Claude runs, and the code it writes.

- They run as a separate user without `sudo` or Docker, which cannot read the files or
  processes of the user that runs GitHub's steps.
- Claude Code removes the token from its commands' environment, and hides its own process
  from them.
- Claude works on a copy. The bot's scripts and prompts, and the Git settings used
  afterwards, come from the original, so changing them in the copy does nothing.
- The project's checks run in a separate job that has no secrets.
- GitHub gives the token only to runs on `main`, and only to the plan and build jobs. See
  [Set up](#set-up).

**Not protected:** Claude's own process, which needs the token to work. A fault in Claude
Code or Linux could still expose it, and commands can use the internet, so a stolen token
could be sent anywhere. The bot throws away a result with an exact copy of the token in it,
but would miss a disguised one.

So an API key from the Claude Console with a low spending limit is safer than a plan token,
which lasts a year.

When changing the bot, never give a secret to a job that runs project code, and never run
project code in the plan or build job outside `run-claude.sh`. The tests check this.

## Set up

The Claude secret goes into a GitHub **environment** that only the `main` branch may use. That is
free for a public repository. Do the steps in this order, as the owner, in a folder with this
repository.

1. Make the environment, and allow only chosen branches:

   ```sh
   gh api --method PUT 'repos/{owner}/{repo}/environments/feature-bot' \
     -F 'deployment_branch_policy[protected_branches]=false' \
     -F 'deployment_branch_policy[custom_branch_policies]=true'
   ```

2. Choose `main`, as a branch and not a tag:

   ```sh
   gh api --method POST 'repos/{owner}/{repo}/environments/feature-bot/deployment-branch-policies' \
     -f name=main -f type=branch
   ```

3. Check the rule. This must print `branch main` and nothing else:

   ```sh
   gh api 'repos/{owner}/{repo}/environments/feature-bot/deployment-branch-policies' \
     --jq '.branch_policies[] | "\(.type) \(.name)"'
   ```

4. Choose how to pay, and save **one** secret. Both commands ask for the value, so it stays out
   of your command history. Never leave out `--env feature-bot`.
   - **An API key is safer.** First [set a firm limit on money](#set-a-firm-limit-on-money). Then:

     ```sh
     gh secret set ANTHROPIC_API_KEY --env feature-bot
     ```

   - To use your Claude plan, run `claude setup-token`, then save the token it prints. It lasts a
     year, and runs count towards the limits of your plan:

     ```sh
     gh secret set CLAUDE_CODE_OAUTH_TOKEN --env feature-bot
     ```

5. Look for a copy in the wrong place. The first command must show your secret. The second must
   show no Claude secret, **under any name**:

   ```sh
   gh secret list --env feature-bot
   gh secret list
   ```

   If the second shows one, delete it with `gh secret delete NAME`. Any workflow on any branch
   could use it. If others could have started one, also replace the token or key.
6. On GitHub, open **Settings** > **Actions** > **General** and turn on **Allow GitHub Actions to
   create and approve pull requests**.

To do steps 1 and 2 on GitHub instead, open **Settings** > **Environments** > **New
environment**. Name it `feature-bot`, set **Deployment branches** to **Selected branches and
tags**, and add `main` as a **Branch**. Do not choose **Protected branches only**: without a
branch protection rule, it allows every branch. Leave **Required reviewers** and **Wait timer**
off, or each run waits for them and holds up the ones behind it.

**If this goes wrong:** without the rule, or with a secret for the whole repository, anyone who
can start a workflow could use the secret from an old copy of this workflow on another branch,
without today's protections. The bot looks for both before it uses a secret, and stops with the
reason `setup`. It cannot see a secret saved under another name. From another branch or a tag it
stops with the reason `branch`. These checks are only a second layer, because a copy could leave
them out. GitHub's rule for the environment is the real protection.

## Start it by hand

```sh
gh workflow run "Feature request" -f request_id=test-1 -f conversation="Add a dark theme"
```

Add `-f skip_questions=true` to build without questions. To answer questions, start it again
with the request, the questions and the answers together in `conversation`.

Each run leaves a file called `result` that says how it went. Runs wait for each other, up to
100 at a time. To try again, start a new run. Running an old one again never asks Claude
or opens a pull request, and gives the reason `rerun`. If a file from an earlier step cannot be
downloaded, the reason is `expired`.

## Settings

| To | Do this |
|---|---|
| Pay by use with an API key, instead of using your plan | `gh secret set ANTHROPIC_API_KEY --env feature-bot`. It is used whenever it exists |
| Go back to your plan | `gh secret delete ANTHROPIC_API_KEY --env feature-bot` |
| Allow another number of runs a day | `gh variable set FEATURE_BOT_DAILY_RUNS --body 10`. From 1 to 99. The default is 5 |
| Change what one run may use | Change `BUDGET` in `feature-request.yml`. See [Limits](#limits) |
| Keep the files of a run for longer | Change `KEEP_DAYS` in `feature-request.yml`. The app must read `result` before then |
| Use another model | `gh variable set FEATURE_BOT_MODEL --body opus`. The default is `sonnet` |
| Turn the bot off | `gh workflow disable "Feature request"` |

Anthropic's [rules](https://code.claude.com/docs/en/legal-and-compliance) say that plan limits
assume ordinary, individual use, and that a plan may not serve other people's requests. Switch
to an API key before other people start using this.

## Limits

| Limit | Default | `reason` in the result |
|---|---|---|
| Runs in 24 hours | 5 | `daily_limit`, with when to try again |
| One plan | about $3, 20 minutes | `run_limit` or `time_limit` |
| One build | about $15, 90 minutes | `run_limit` or `time_limit` |

- **Runs** are counted by `check-limit.sh`, from GitHub's own list, before Claude starts. It
  looks at the 24 hours before the run was asked for. Failed runs, cancelled runs and runs that
  only asked questions count. Runs that never reached Claude do not. If the list cannot be read,
  nothing starts, and the reason is `limit_check`.
- **Dollars** are Claude Code's own
  [estimate](https://code.claude.com/docs/en/agent-sdk/agent-loop#budget-headroom), at API
  prices. It works the same with a plan, which is not charged that amount. A run can go slightly
  over. A run that is stopped opens no pull request, but what it used is still spent.

**These limits prevent accidents and ordinary overuse. They are not a firm limit on money.**
Five runs a day could still cost about $90 a day. They also do not stop anyone who can delete
runs, or change the repository's variables or these files. The app's token
[can delete runs](#the-apps-github-token).

### Set a firm limit on money

Only Anthropic can enforce one, on an API key that nothing else uses. As an admin of your
organization in the [Claude Console](https://platform.claude.com/):

1. Under [Workspaces](https://platform.claude.com/settings/workspaces), choose **Create
   workspace** and make one for this bot. A limit on the default workspace might not cover
   everything.
2. Under [Spend limits](https://platform.claude.com/spending/spend-limits), find **Workspace
   limits**, select that workspace, and choose **Set limit** next to **Monthly spend limit**.
3. Under [API keys](https://platform.claude.com/settings/keys), select that workspace, choose
   **Create key**, and make sure the key works only in that workspace.
4. Run `gh secret set ANTHROPIC_API_KEY --env feature-bot` and paste the key. The environment must
   [exist first](#set-up).

Anthropic explains [workspace limits](https://platform.claude.com/docs/en/manage-claude/workspaces#workspace-limits)
and [how to make a workspace and key](https://support.claude.com/en/articles/9796807).

## The app's GitHub token

The app starts the bot with a fine-grained personal access token. The main README says how to make
one, under [Feature requests](../../README.md#feature-requests). Keep to this:

- **Only this repository, and only Actions: Read and write.** GitHub adds read access to metadata.
- Give it a short expiry, such as 90 days.
- Keep it only on the server. Never send it to a browser, write it to a log, or send it to the
  address that GitHub gives for downloading a file, which belongs to a storage service.
- Leave it blank in preview copies.

**Someone who steals it could:**

- start the bot on `main` with their own request. That spends money, and can open pull requests
  with code they asked for
- delete runs, so that the daily limit forgets them. Then only a
  [firm limit on money](#set-a-firm-limit-on-money) stops the spending
- start any other workflow that can be started by hand, from any branch, including old copies of
  this one. Those get no Claude secret, but can use whatever else that copy allows. So delete old
  branches that have one
- run old runs again with debug logging, which shows the whole request, or with GitHub's debugger,
  which can run commands in a job. The jobs here that hold the Claude secret or can write do not
  run again
- approve tests that wait for approval, cancel runs, turn workflows off, and delete logs, files and
  caches

**They could not** read the Claude secret through GitHub, use it from another branch, change the
environment or its rule, change code or settings, save secrets, merge, or reach other repositories.
GitHub asks for [other permissions](https://docs.github.com/en/rest/authentication/permissions-required-for-fine-grained-personal-access-tokens)
for those. A request still reaches Claude, whose own process holds the secret: see
[Who can read the Claude token](#who-can-read-the-claude-token).

**If it may be stolen:**

1. On GitHub, open your own **Settings** > **Developer settings** > **Personal access tokens** >
   **Fine-grained tokens**, and choose **Delete** next to it. It stops working.
2. Run `gh workflow disable "Feature request"`, and look at the recent runs and pull requests.
   Runs could be missing from the list.
3. Make a new token, and turn the bot on again with `gh workflow enable "Feature request"`.

## Test the scripts

`./test.sh` uses a made-up Claude, GitHub and token, so it costs nothing. On GitHub it also
runs `test-isolation.sh`, which tries to reach the token with the real Claude Code and a
made-up Anthropic. That part is skipped elsewhere, because it changes the computer.
