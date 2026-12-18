# Settings editor

The settings editor reads and writes Fortnite's `ClientSettings` files in your
Epic cloud storage. It uses the game's own settings model, tabs and names.

## Open a file

1. Open **Settings**.
2. Tap **Open Fortnite settings**, then **Open the settings editor**.
3. Pick one file from the list.

The list comes from your Epic cloud storage. The file you used last comes first.
The other files are newest first. Each row says the file name, its size and when
the game last wrote it.

Nothing opens until you pick a file. If the cloud list cannot be read, the app
says so and keeps any cached list it already has. A retry reads the list again.

## Edit settings

- The editor has the game's tabs, sections and setting names.
- A setting row says its name and value. A value you changed in the draft is
  marked as changed.
- Open a row to change its value. Number, choice, switch and binding rows have
  their own dialogs.
- Search finds settings by name or word.
- A row the file cannot describe is skipped and named. The rest of the tab still
  opens.

Changes are a draft in the app until you tap Save. The app does not write until
Save.

## What Save does

The save follows this order:

1. **Check that Fortnite is closed.** If the game runs, the app refuses to save.
   The game would write its own copy back.
2. **Check Epic's copy is still the file you opened.** The app reads the file's
   hash from the cloud listing and compares it with the hash it loaded. If Epic's
   copy changed, the app refuses and says so.
3. **Build the edited file.** The requested changes are applied to the original
   bytes.
4. **Keep a local backup.** The replaced file is written to
   `fortnite-settings-backups/` in the app's files folder before upload.
5. **Upload once.** The app sends one PUT to Epic's cloud storage.
6. **Read the file back.** The app reads the cloud listing again and compares
   Epic's hash with the SHA-1 of the bytes it sent.
7. **Speak the result.** The app says the file is saved only when the hash
   matches. A mismatch shows the hash Epic holds and never says saved.

A failed call gives one plain sentence with Epic's status and error code when
Epic answered. It writes one log line with the call, file, status, the first 200
characters of the body and the code location. Tokens, device keys and account ids
are removed from the log.

## Backups

- The newest 10 backups are kept.
- A backup name holds the time and the first 8 characters of the file's SHA-1.
  It never holds an account id.
- The editor has a backup action that says where the newest backup is.
- Sign-out clears the backups, so one account's file never answers for another.
- A daily WorkManager job deletes backups older than the newest 10. It does not
  use the network.

## Files and format

- The settings reader and writer live in `kotlin-core/settings-core`.
- `ClientSettings` walks the settings file at game byte offsets. The walk, table
  data, keybind and controller tables match the FA11y Python reference through
  fixtures in `kotlin-core/fixtures/`.
- `SettingsBridge` joins the editor screen to the settings module.
- `SettingsSaveGuard` holds the refusal messages and hash checks.
- `SettingsSaveFlow` runs the save steps and returns the sentence and log lines.
- `SettingsBackupStore` saves, lists and prunes local backups.

The settings catalogue and type data are derived from FA11y and the game files.
See `kotlin-core/fixtures/python-reference/fa11y_settings/`.

## Limits

- This is not a general cloud file manager. There is no screen to download,
  upload or delete arbitrary cloud saves. The app only reads the cloud file list
  and file contents for the settings editor.
- The app refuses a partial or unreadable loadout or settings file instead of
  writing guessed data.
- The editor writes to the picked cloud file. It does not edit a game file on
  the PC or console.
- The app cannot confirm that Fortnite accepted the settings until the game
  reads the file on its next start.
