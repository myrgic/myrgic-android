# myrgic-android

The Stage on an Android phone: the rooms of a CogOS kernel, what is said in them, their boards and their agent runs. Kotlin and Jetpack Compose, Android 8.0 and later.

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

## What it does not do

- Notify. The installed Stage web app already receives push; the key door offers none.
- Change the board, send files or start runs.
- End the sign-in on the Stage. Signing out erases it from the phone only.

## Layout

- `core`: the connector client in plain Kotlin, written to cogos `docs/stage-connector-contract.md`.
- `app`: the screens. Colors and type come from `myrgic/design`.

## Build and test

Needs JDK 17 or later and the Android SDK.

    ./gradlew :app:assembleDebug
    ./gradlew :core:test :app:testDebugUnitTest

The screen tests leave a picture of each screen in `app/build/screens`. `:core:test -PstageLink=<link>` also runs a live test. It posts to the first room it finds, so give it a throwaway kernel. `-PstageAddress=<http address>` does the same through a sign-in, which someone has to approve on that kernel's paired screen.
