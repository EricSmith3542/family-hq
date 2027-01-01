# 0007: Feature requests

- **Date:** 2026-12-31
- **Status:** Proposed

## What it does

Anyone in the household describes what the app should do. Claude plans it and, only if it must,
asks questions. Then it builds the change and opens a pull request for a person to review. The bot
is described in [its README](../../.github/feature-bot/README.md).

## Decisions

| Question | Decision |
|---|---|
| Where does the bot run? | On GitHub's temporary computers, away from the household's data. This server only starts it and collects the result, so no port is opened |
| Who can use it? | Everyone signed in. Anyone can also answer questions or try again |
| How many? | 10 runs per person and 20 in total in 24 hours. The bot's own limit is lower |
| Can a request be private? | No, unlike in [0005](0005-accounts-and-privacy.md#shared-and-private). What the bot writes is public on GitHub, so a private option would promise too much. The form warns about this |
| Can questions be skipped? | Yes, when sending the request or when the questions arrive. After 5 rounds of questions, it builds without asking more |
| Can it merge? | Never. A person reviews and merges every pull request, then updates the app |
| Who pays? | The owner's Claude subscription for now. An API key replaces it by adding a secret on GitHub, with no change to the app |
| Does it work offline? | No. It needs a connection, like reminders |
| Who is notified? | The person who asked: about questions, a pull request or a failure |

## The GitHub token

The server needs a token that can start the bot and read its results. It allows only Actions, on
only this repository, so it cannot change code or merge. It could still start or stop other
workflows there. It stays on the server, in `.env`, and the app never sends it to a browser. The
preview copy never gets it.

The app never sees the Claude token or API key.

## If something goes wrong

- Each run has a random key in its name. If GitHub's answer is lost, the server looks for that
  name before trying again, so that a request is not built twice.
- While GitHub cannot be reached, the server keeps trying to start a run for about 10 minutes.
- GitHub keeps a result for 7 days. If the server is off for longer, the request fails and can be
  tried again, but the pull request may already exist.
