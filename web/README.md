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
