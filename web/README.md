# Web app

React and TypeScript, built with Vite. Needs Node 24.

If Node came from Homebrew, add it to your path first:

```sh
export PATH=/opt/homebrew/opt/node@24/bin:$PATH
```

```sh
npm ci          # install the exact dependency versions
npm run dev     # start on http://127.0.0.1:5173, Ctrl+C to stop
npm test        # run the tests
npm run lint    # check for common mistakes
npm run build   # check types and build into dist/
```

`npm run dev` needs the [preview copy](../README.md#preview-copy) running as well. It uses
that copy's server, sync service and data.

## Browser tests

These act as two people in Google Chrome. They use a separate copy of the app with its
own database, and stand-ins for the AI and Google. In the main folder, start it, and
remove it when you are done:

```sh
docker compose -f compose.yaml -f compose.test.yaml up --build --wait
docker compose -p family-hq-test down -v
```

In between, run `npm run test:browser` in this folder.

## How data reaches the page

- The page reads and changes only a database on this device, so it works offline.
  `src/sync/schema.ts` describes it.
- Changes go to our server at `/api/changes`, which applies the
  [rules](../docs/decisions/0004-keep-data-someone-still-uses.md).
- Subscriptions are the exception. They can be seen offline, but changes go straight to
  the server and need a connection.
- Other people's changes arrive from PowerSync, a separate service. What each person
  receives is set in `../sync/streams.yaml`.

## Adding a feature

Home shows one icon for each feature in `src/features.ts`, in that order.

1. Give the feature its own folder in `src/`, with a `feature.tsx` that describes it.
   Copy `src/status/feature.tsx`, the simplest one. `src/shell/feature.ts` explains each
   part.
2. Add it to the list in `src/features.ts`.

It then has an icon, its own address, and a way back to Home.

- **Icon:** either a line drawing with a color, which each theme styles, or your own
  square picture. Put a PNG or SVG in `public/icons/` and use
  `icon: { image: '/icons/meals.png' }`. Other file types are not kept for offline use.
- **Address:** `id: 'meals'` becomes `/meals`. `/api`, `/sync`, `/actuator`, `/assets`,
  `/icons` and `/gmail-connected` are taken.
- **Leaving a screen closes it.** Anything that must keep going goes in `Everywhere`.

## Themes

`src/theme/themes.css` describes each theme, and `src/theme/themes.ts` lists them for the
Theme menu. The first one is the default. Use the names set there, such as
`var(--surface)`, rather than colors, so that a new screen fits every theme.

## Installing and offline use

The app can be installed, and opens without a connection after the first visit. This
works only in the built app, so test it with the
[preview copy](../README.md#preview-copy) rather than `npm run dev`.

- The app looks for a new version when it is opened or returned to, and shows an
  Update button when one is ready.
- `src/sw.ts` runs in the background to open the app offline and show notifications. It
  must stay at `/sw.js`, or installed copies stop updating.
- `public/icon.svg` is a placeholder. If you replace it, also recreate the three PNG
  files at the sizes in their names.
