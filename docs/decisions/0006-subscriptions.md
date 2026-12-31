# 0006: Subscriptions

- **Date:** 2026-12-31
- **Status:** Proposed

## What it does

People enter what they pay for regularly, with its cost, how often it renews and the next
renewal. A table shows them, soonest first. Each can have a reminder before every renewal,
and a stats screen adds up the cost per month and per year.

Finding subscriptions in email was built first, then set aside as more than is needed now.
It is kept in [pull request 3](https://github.com/EricSmith3542/family-hq/pull/3).

## Decisions

| Question | Decision |
|---|---|
| Who sees it? | Everyone, unless marked private, as in [0005](0005-accounts-and-privacy.md#shared-and-private) |
| Does it work offline? | No. It needs a connection, like reminders |
| Which currency? | One for the household, so that everything can be added up. `CURRENCY` in `.env`, and USD without it |
| What happens on a renewal date? | The table moves on to the next one by itself |
| When is a reminder sent? | At 9:00, the chosen number of days before. The time zone is that of whoever last saved the subscription |
| What if that moment has passed? | It is sent at once, so that no renewal goes by without one |
| What if a reminder is ignored? | It is finished once the renewal has passed, and the next one is planned. A snoozed one is still sent |
| What does "Cancelled" do? | Removes the subscription and its reminders. The row stays in the database, but the app cannot show it |
| What if two people act at once? | As in [0004](0004-keep-data-someone-still-uses.md): nobody can change or cancel what someone else just edited without seeing it first. An edit by someone who had not seen a cancellation brings the subscription back |

A year counts as 52 weeks, and a month as a twelfth of a year.

Each reminder is an ordinary one, so it can be snoozed or finished in Reminders, where these
have a section of their own that is closed at first. Finishing one does not stop the ones for
later renewals.
