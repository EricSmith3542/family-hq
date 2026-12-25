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

Start the [server](../server/README.md) as well, or the page will report that it is
not working.

## Installing and offline use

The app can be installed, and opens without a connection after the first visit. This
works only in the built app, so test it with the
[whole app](../README.md#run-the-whole-app) rather than `npm run dev`.

- New versions install themselves when the app is opened or returned to.
- `public/icon.svg` is a placeholder. If you replace it, also recreate the three PNG
  files at the sizes in their names.
