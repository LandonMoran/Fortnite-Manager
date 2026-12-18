# Release signing

The release APK is signed with a private key that is not in this repository.
Older builds used a key file in the tree; that file is gone. Nothing in this tree
can sign a release again.

## Where the key lives

The key is in four GitHub Actions secrets on the repository. It is never
committed, printed in a log or kept as a normal file.

| Secret name | What it holds |
| --- | --- |
| `RELEASE_KEYSTORE_BASE64` | The keystore file, base64-encoded with no line breaks |
| `RELEASE_KEYSTORE_PASSWORD` | The keystore password |
| `RELEASE_KEY_ALIAS` | The key alias |
| `RELEASE_KEY_PASSWORD` | The key password |

The public certificate details (subject, key type and SHA-256 fingerprint) are
in `tools/check-release-signer.sh`. That script is the source of truth for the
check. Do not put a password, keystore file or private key in a document, a
commit, an issue or a chat.

## How a release uses it

`.github/workflows/release.yml` does this in order:

1. **Check the secrets.** If any of the four is missing, the job stops. A release
   never falls back to a key in the tree or to a debug key.
2. **Write the key** to a temporary runner path for this run only, readable by
   the runner user alone.
3. **Build** with `KEYSTORE_FILE`, `KEYSTORE_PASSWORD`, `KEY_ALIAS` and
   `KEY_PASSWORD` in the environment. `REQUIRE_RELEASE_SIGNING=1` makes Gradle
   stop if the key is missing.
4. **Check the signer** with `tools/check-release-signer.sh`. It fails on the old
   certificate, on an Android debug key, on more than one signer, or on a key
   that is not the expected one.
5. **Delete the key** from the runner, even if a step failed.

Nothing is published until the signer check passes.

## Rotate the key

Do this only if the key leaks or before it expires.

1. Make a new key outside the repository:

   ```bash
   keytool -genkeypair -keystore release.jks -storetype PKCS12 -alias release \
     -keyalg RSA -keysize 4096 -sigalg SHA256withRSA -validity 10950 \
     -dname "CN=Fortnite Cloud Sync, OU=Android Release, O=Fortnite Cloud Sync, C=US"
   ```

   Use a long random password. Do not paste the password into a chat, a commit,
   an issue or a log.

2. Save the new values in repository **Settings -> Secrets and variables ->
   Actions**, with the same four names as the table. For the keystore, paste
   `base64 -w0 release.jks` with no line breaks. Keep your own offline copy of
   the keystore. GitHub never shows a secret again.

3. Read the new fingerprint with `keytool -list -v -keystore release.jks` and
   update `tools/check-release-signer.sh`.

4. Delete the local copy of `release.jks`.

5. Merge to `main`. The release workflow proves the new key on the next build.

## After a key change

Install one build by hand once. Android asks you to remove the old app first.
Your saved sign-in stays.
