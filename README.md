# myrgic-android

The Stage on an Android phone: the rooms of a CogOS kernel, what is said in them, their boards and their agent runs. Kotlin and Jetpack Compose, Android 8.0 and later.

## Connect

The app takes a connector link, `https://<host>/mcp-connector/<key>/mcp`, which the owner makes on the Stage. The key is stored encrypted with a key from the Android Keystore, is left out of backups, and is sent only to the host in the link.

## What it does

- Lists the rooms the link may open, newest activity first.
- Follows an open room live while the app is on screen, starting at the newest 50 lines.
- Posts a line, with or without waking the room's agent.
- Shows the board, and the room's runs with their task and report. A run this link started can be stopped.
- Opens the Stage's approvals page in the browser. Approvals are answered only there, by design of the connector.

## What it does not do

- Notify. The installed Stage web app already receives push; the key door offers none.
- Change the board, send files or start runs.
- Sign in with OAuth. The kernel admits a fixed list of clients (`serve_stage_ui_oauth_door.go`), and this app is not on it. Until it is, lines posted here carry the shared `claude-web` name, marked as the owner's relayed words (`relay: true`).

## Layout

- `core`: the connector client in plain Kotlin, written to cogos `docs/stage-connector-contract.md`.
- `app`: the screens. Colors and type come from `myrgic/design`.

## Build and test

Needs JDK 17 or later and the Android SDK.

    ./gradlew :app:assembleDebug
    ./gradlew :core:test :app:testDebugUnitTest

The screen tests leave a picture of each screen in `app/build/screens`. `:core:test -PstageLink=<link>` also runs a live test. It posts to the first room it finds, so give it a throwaway kernel.
