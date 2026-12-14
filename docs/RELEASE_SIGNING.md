# Release signing

The release APK is signed with a private key that is **not** in this repository.
Older builds were signed with `app/debug.keystore`, which sat in the tree, so
anyone could copy it. That file is gone. Nothing in this tree can sign a release
again.

## Where the key lives

The key is a GitHub Actions secret on this repository. It is never committed,
never printed in a log, and never a normal file.

| Secret name | What it holds |
| --- | --- |
| `RELEASE_KEYSTORE_BASE64` | The whole keystore file, base64-encoded |
| `RELEASE_KEYSTORE_PASSWORD` | The keystore password |
| `RELEASE_KEY_ALIAS` | The key alias (`release`) |
| `RELEASE_KEY_PASSWORD` | The key password (same as the keystore password) |

The certificate (public half):

- Subject: `CN=Fortnite Cloud Sync, OU=Android Release, O=Fortnite Cloud Sync, C=US`
- Key: RSA 4096, SHA256withRSA
- SHA-256 fingerprint:
  `65:B6:EA:BF:46:F3:2D:1A:B5:83:99:7D:53:AE:D3:B8:C7:A2:BD:A7:97:EC:63:5E:C1:DE:44:C1:2B:57:ED:48`
- Valid until 2056-12-05

## How a release uses it

`.github/workflows/release.yml` does this, in order:

1. **Check the secrets.** If any of the four is missing, the job stops with an
   error. A release never falls back to a key in the tree or to a debug key.
2. **Write the key** to `$RUNNER_TEMP` for this run only, readable by the runner
   user alone.
3. **Build** with `KEYSTORE_FILE`, `KEYSTORE_PASSWORD`, `KEY_ALIAS` and
   `KEY_PASSWORD` in the environment. `REQUIRE_RELEASE_SIGNING=1` makes Gradle
   stop if the key is not there.
4. **Check the signer** with `tools/check-release-signer.sh`. It prints the
   signer's subject and SHA-256, and fails on the old certificate, on an Android
   debug key, on more than one signer, or on a key that is not the one above.
5. **Delete the key** from the runner, even if a step failed.

Nothing is published until the signer check passes.

## Rotate the key

Do this only if the key leaks, or before it expires.

1. Make a new key outside the repository:

   ```bash
   keytool -genkeypair -keystore release.jks -storetype PKCS12 -alias release \
     -keyalg RSA -keysize 4096 -sigalg SHA256withRSA -validity 10950 \
     -dname "CN=Fortnite Cloud Sync, OU=Android Release, O=Fortnite Cloud Sync, C=US"
   ```

   Use a long random password. Do not paste the password into a chat, a commit,
   an issue or a log.

2. Save the new values: repository **Settings → Secrets and variables →
   Actions**, same four names as the table above. For the keystore, paste
   `base64 -w0 release.jks` with no line breaks. GitHub never shows a secret
   again, so keep your own copy of the keystore somewhere safe and offline.

3. Read the new fingerprint (`keytool -list -v -keystore release.jks`) and put it
   in `tools/check-release-signer.sh` (`EXPECTED_SHA256`) and in this file.

4. Delete the local copy of `release.jks`.

5. Merge to `main`. The release workflow proves the new key on the next build.
   Users install that one build by hand (below).

## After a key change: install once by hand

Install this one by hand once. Android will ask you to remove the old app first.
Your saved sign-in will stay.
