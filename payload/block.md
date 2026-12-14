## [1.0.51] - 2026-12-14

Two fixes for the sign-in screen, and nothing else changed.

### The sign-in page shows again
- **The blank sign-in page is gone.** 1.0.50 let the browser open new windows and handed the
  page to the new window. The browser then showed an empty window instead of Epic's page.
  New windows are off again, so the browser keeps the page it was given.
- **Signing in starts on Epic's sign-in page again.** 1.0.50 started on
  `accounts.epicgames.com/fnauth`, but that address answers a signed-out browser with a
  redirect to `www.epicgames.com/id/login` and a different Epic client, and it does not render.
  The page with the form is the start page, and the page reader is unchanged.

### The sign-in screen no longer prints its log
- **The log lines are off the screen.** The steps log still runs, and the Copy button in the top
  bar still copies it, but no line is drawn on the screen. The screen now holds Epic's page, one
  spoken status line, and the Leave sign-in button.

