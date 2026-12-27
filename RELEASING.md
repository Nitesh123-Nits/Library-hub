# Releasing

A release goes to **Maven Central** (anyone can use it, without a token) and to GitHub Packages.

## Once: get access to Maven Central

You need a computer with `gpg` for step 3. On Windows it comes with Git Bash or [Gpg4win](https://www.gpg4win.org).
**Never put the key, its passphrase or the token into a chat, an issue or the repository.**

1. **Account.** Open <https://central.sonatype.com>, choose *Sign in*, then *GitHub*, with the account that owns this repository.
   Under *View Namespaces*, check that your `io.github...` namespace is **Verified**, and that it is spelled exactly like the
   `groupId` in the `pom.xml` files: `io.github.nitesh123-nits`. If capitals differ, change the files first.

2. **Token.** In your Central account, generate a *user token*. It shows a username and a password, once.

3. **Signing key.**

   ```bash
   gpg --gen-key                                              # name, email, and a strong passphrase
   gpg --list-secret-keys --keyid-format LONG                 # copy the ID after "sec   ed25519/" or "sec   rsa.../"
   gpg --keyserver keyserver.ubuntu.com --send-keys KEY_ID    # others check signatures with this public half
   gpg --armor --export-secret-keys KEY_ID                    # the private key, for step 4
   ```

   Keep a backup of the private key and passphrase in a password manager. The key expires after a while; extend it with
   `gpg --edit-key KEY_ID`, then `expire`, then `save`, and send it to the key server again.

4. **Secrets.** In this repository: *Settings → Secrets and variables → Actions → New repository secret*.

   | Name | Value |
   |---|---|
   | `CENTRAL_USERNAME` | Token username from step 2 |
   | `CENTRAL_PASSWORD` | Token password from step 2 |
   | `GPG_PRIVATE_KEY` | Everything the last command printed, including the BEGIN and END lines |
   | `GPG_PASSPHRASE` | The passphrase from step 3 |

## Every release

1. On GitHub, create a release with a new tag named `<folder>-v<version>`, such as `pii-shield-v0.2.0`.
   The version in the files does not matter; the tag sets it.
2. Wait for the *Release* workflow. It tests, signs, and uploads the library, and attaches the playground app.
3. Open <https://central.sonatype.com/publishing/deployments>, look at the files, and press **Publish**.
   Until then nothing is public. **Afterwards it can never be changed or deleted**, only followed by a new version.

Without the secrets, the workflow skips Maven Central with a warning and does the rest.

To publish without pressing the button, once you trust the process, set `autoPublish` to `true` in the `release` profile.

## What is checked beforehand

Every build rehearses a Central release with a throwaway key: that the documentation builds, that each library has its
sources, documentation and signatures, and that no sample is included.

## Versions

Below 1.0.0, a minor version (0.2 → 0.3) may break users. Say so in the release notes.
Versions 0.1.x used the group IDs `io.piishield` and `io.libraryhub`, on GitHub Packages only.
