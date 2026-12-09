# UI tests

Browser-side checks for the front-end, which has no build step.

```bash
npm install && npx playwright install chromium    # once
npm run smoke          # jsdom: runs the real page scripts against scripted API responses
npm run layout         # Chromium: phone, tablet and desktop widths; fails on horizontal overflow,
                       #   stray "null/undefined/NaN" text, a misplaced mobile tab bar, a broken search dialog
npm run screenshots    # renders the README screenshots into ../docs/screenshots
```

- `mock-api.js` holds the demo data shared by all three scripts. It deliberately includes very long, space-less names to
  stress the layout; `readme-shots.js` swaps them for friendly ones.
- `layout` writes its screenshots to `../.ui-shots` (ignored by git). CI uploads them when it fails.
