# 0008: Meals

- **Date:** 2027-01-01
- **Status:** Proposed

## What it does

People keep a list of the food in stock and a collection of recipes. Food is typed in, or read
from a photo of a receipt. Saved recipes are sorted by how little is missing for each, and new
ones can be suggested from the stock and saved.

## Decisions

| Question | Decision |
|---|---|
| Who sees it? | Everyone, unless marked private, as in [0005](0005-accounts-and-privacy.md#shared-and-private) |
| Does it work offline? | No. It needs a connection, like [subscriptions](0006-subscriptions.md) |
| Which model? | Claude, through the Messages API with an API key, behind the server's own interface, as in [0001](0001-foundation.md#ai-started-by-hand-first-scheduled-later). Using a Claude subscription is not built |
| What leaves the server? | Only the receipt photo, or the names of the stock the person can see. Stock and recipes are stored only on this server |
| Is the photo kept? | No |
| Is anything saved without asking? | No. A person checks what was read from a receipt, or a suggested recipe, and then saves it |
| What limits the cost? | Each person can make 30 requests in 24 hours, including failed ones. Suggestions are reused until the stock's names change or new ones are asked for |
| What if two people act at once? | As in [0004](0004-keep-data-someone-still-uses.md): nobody can remove what someone else just edited without seeing it first. An edit by someone who had not seen a removal brings it back |
| Amounts | Free text. Cooking does not reduce the stock |

## Safety

- A receipt may hold any text, so the model gets **no tools** and must answer in a fixed shape.
  The server limits the number and length of everything it returns.
- The key, photos and answers are never logged. The key stays on the server.
- The preview and test copies never get the key.

## Limits

- Matching a recipe to the stock compares words, so it is approximate. Water, salt and pepper
  are assumed to be there.
- Suggestions are kept in the server's memory, so restarting the server asks again.
- Used up food and deleted recipes stay in the database, but the app cannot show them.
