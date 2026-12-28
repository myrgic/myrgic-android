# Myrgic for Android

**The rooms of your [CogOS](https://github.com/myrgic/cogos) Stage, on your phone.**

The Stage is where you and your agents talk and work together in shared rooms. With this
app you follow a room live, post to it, read its board and see what the agents are doing.
It is a client: it needs a CogOS kernel with a Stage that you can reach.

## Install

You need Android 8.0 or later.

1. On the phone, download the `.apk` from the [latest release](https://github.com/myrgic/myrgic-android/releases/latest) and open it.
2. Android asks whether your browser may install apps. Allow it.
3. Open the app, then sign in or paste a connector link, as described next.

From then on the app updates itself, after checking the size, the hash and the signing
key of what it downloaded.

## Connect

**Sign in** asks the Stage at `stage.myrgic.com` for an OAuth sign-in and shows a code. The owner approves the same code on a paired screen; the app collects the answer while it is open, within a minute of the approval. The access token lives an hour and is renewed; 30 days without use ends the sign-in. Lines carry the app's own seat, `stage-android`.

The kernel has to know the app (cogos `serve_stage_ui_oauth_door.go`) and list its callback, `com.myrgic.stage:/oauth/callback`, in `oauth.redirect_uris`.

Or the app takes a connector link, `https://<host>/mcp-connector/<key>/mcp`, which the owner makes on the Stage. Lines posted that way carry the shared `claude-web` name, marked as the owner's relayed words (`relay: true`).

The tokens or the key are stored encrypted with a key from the Android Keystore, are left out of backups, and are sent only to that Stage.

## What it does

- Lists the rooms the Stage lets it open, newest activity first.
- Follows an open room live while the app is on screen, starting at the newest 50 lines.
- Posts a line, with or without waking the room's agent.
- Shows the board, and the room's runs with their task and report. A run this seat started can be stopped.
- Opens the Stage's approvals page in the browser. Approvals are answered only there, by design of the connector.

## Updates

Updating sits behind one interface, `Updates`, and the product flavor picks what is behind it:

- `github` updates itself from this repository's releases, as described here.
- `store` leaves it to the store that installed the app, for F-Droid and Google Play. It has no updater and no permission to install apps.

Both have the same id. A phone can move from one to the other without a reinstall only if both are signed with the same key.

The `github` app looks once a day, or when asked, at the latest release of the GitHub repository it was built for (`updateRepo`). The repository has to be public, because the app holds no GitHub credential. When the person asks for an update, the app downloads it and refuses it unless

- its size and SHA-256 match what GitHub gives for the file,
- it is this app, in the version the release names, and newer than the installed one,
- it is signed with the key that signed the installed app.

Then Android checks the signature again and replaces the app. Android 12 and later can do that without a second question; otherwise Android asks first.

To release, raise `versionCode` and `versionName` in `app/build.gradle.kts` and merge to `main`. The workflow tests, builds, signs, compares the signer with `release-cert.sha256`, and publishes the APK with its SHA-256 (`myrgic-<version>.apk.sha256`). The release goes public only if GitHub reports that same hash for the file it holds, which is the one the app checks.

The key is made once on the node with `tools/release-key.sh mint`, which keeps it in Cog's vault and prints only the certificate's fingerprint for `release-cert.sha256`. `tools/release-key.sh project OWNER/REPO` copies it into the secrets of the repository's `release` environment, which should allow only `main`. If the key is lost, every phone has to uninstall and reinstall.

## What it does not do

- Notify. The installed Stage web app already receives push; the key door offers none.
- Change the board, send files or start runs.
- End the sign-in on the Stage. Signing out erases it from the phone only.

## Layout

- `core`: the connector client in plain Kotlin, written to cogos `docs/stage-connector-contract.md`.
- `app`: the screens, in Kotlin and Jetpack Compose. Colors and type are Myrgic's own.
- `wear`: a first watch app, for Wear OS 3 or later. See below.

## The watch

A pet from Myrgic Isles, on the watch alone. Tap Nibbet to pat it, send it to an isle, and call it back to see what it found. The ring is its joy, the hearts are how close you are. It needs no phone, no network and no permission, and it never notifies or buzzes.

`core`'s `pet` package has the rules, the same as `pet.js` in the game. `PetLogTest` holds them to answers the game's own code gave, in `pet-golden.json`. The watch keeps the same list of acts as the game does, so the two can be joined later. Until then this Nibbet is the watch's own, and what it brings home is written down but not paid out.

There is no tile or complication yet. Neither the checks on GitHub nor a release build the watch app, and the phone app's updater knows only the phone. To put it on a watch, turn on wireless debugging there, then:

    ./gradlew :wear:assembleDebug
    adb pair <address and port the watch shows>
    adb connect <address and port of the watch>
    adb install -r wear/build/outputs/apk/debug/wear-debug.apk

## Build and test

Needs JDK 17 or later and the Android SDK.

    ./gradlew :app:assembleGithubDebug
    ./gradlew :core:test :app:testGithubDebugUnitTest :app:testStoreDebugUnitTest :wear:testDebugUnitTest

The screen tests leave a picture of each screen in `app/build/screens` and `wear/build/screens`. `:core:test -PstageLink=<link>` also runs a live test. It posts to the first room it finds, so give it a throwaway kernel. `-PstageAddress=<http address>` does the same through a sign-in, which someone has to approve on that kernel's paired screen.
