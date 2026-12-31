# Feature request bot

Turns a feature request into a pull request, using Claude. The app will start it. Until
then, start it by hand.

1. **Plan.** Claude reads the code. If it needs to know more, the run ends with questions.
2. **Build.** Claude makes the change and tests it.
3. **Open a pull request.** It is a draft if any test failed.

**Everything is public,** including the request, questions and plan.

## It never merges

- The jobs that run Claude can only read from GitHub.
- `publish.sh`, a fixed script, opens the pull request. It has no way to merge, and refuses
  any change to `.github/`.
- Tests on the pull request wait until someone presses **Approve workflows to run**, and
  the "Protect main" rules require them.

Keep all three when changing the bot, and leave auto-merge off for the repository.

## Set up

1. Run `claude setup-token`, then save the token it prints. The command asks for it, so it
   stays out of your command history:

   ```sh
   gh secret set CLAUDE_CODE_OAUTH_TOKEN
   ```

   It lasts a year. Runs count towards the limits of your Claude plan.
2. On GitHub, open Settings > Actions > General and turn on **Allow GitHub Actions to
   create and approve pull requests**.

## Start it by hand

```sh
gh workflow run "Feature request" -f request_id=test-1 -f conversation="Add a dark theme"
```

Add `-f skip_questions=true` to build without questions. To answer questions, start it again
with the request, the questions and the answers together in `conversation`.

Each run leaves a file called `result` that says how it went. Runs wait for each other.

## Settings

| To | Do this |
|---|---|
| Pay by use instead of using your plan | `gh secret set ANTHROPIC_API_KEY`. It is used whenever it exists |
| Go back to your plan | `gh secret delete ANTHROPIC_API_KEY` |
| Use another model | `gh variable set FEATURE_BOT_MODEL --body opus`. The default is `sonnet` |
| Turn the bot off | `gh workflow disable "Feature request"` |

Anthropic's [rules](https://code.claude.com/docs/en/legal-and-compliance) describe plans as
being for individual use. Switch to an API key before other people start using this.

## Test the scripts

`./test.sh` uses a made-up Claude and GitHub, so it costs nothing.
