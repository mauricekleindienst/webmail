# Bulwark for Android

A native Android mail client (Kotlin, Jetpack Compose) for [Stalwart Mail Server](https://stalw.art/), built in this fork of [Bulwark Webmail](https://github.com/bulwarkmail/webmail). It talks to Stalwart over JMAP directly, the way the web client in `lib/jmap/client.ts` does. You don't need a Bulwark server.

This is a community fork. The upstream Bulwark project does not publish or support it.

## Features

| | |
| --- | --- |
| Sign in | Server URL, username and password (HTTP Basic, the same as the web client's default). Session discovery runs through `/.well-known/jmap` and follows Stalwart's redirect to `/jmap/session`. |
| Credentials | Kept on the device. The password is encrypted with an AES-GCM key that stays in the Android Keystore. App backup is turned off. |
| Mailboxes | Drawer sorted by role (Inbox, Drafts, Sent, Archive, Junk, Trash), then folders, with unread counts |
| Message list | Newest first, loads more as you scroll, pull to refresh, full-text search, unread and starred markers, attachment icon |
| Reading | HTML shown in a WebView with JavaScript off and a CSP. Remote images and tracking pixels are blocked until you tap *Load remote images*. Links open in the browser. Plain-text fallback. |
| Actions | Star, mark unread, archive, delete (moves to Trash, or deletes for good when the message is already in Trash) |
| Attachments | Download to *Downloads* through Android's DownloadManager |
| Writing | New message, Reply, Reply all, Forward. You pick the sending identity, and Cc/Bcc are available. Replies keep `In-Reply-To`/`References`. Sending uses `Email/set` and `EmailSubmission/set` with `onSuccessUpdateEmail`, so the message moves from Drafts to Sent only once it has been submitted, the same as upstream. |
| System | Opens `mailto:` links. Light and dark theme in Bulwark's colours. English and German. |

Not built yet: push (JMAP EventSource or UnifiedPush), offline cache, OAuth/OIDC sign-in, multiple accounts, sending attachments, threaded conversation view, calendar, contacts and files.

## Build

Requirements: JDK 17 or newer, and the Android SDK with platform 37.

```bash
cd android
./gradlew testDebugUnitTest assembleDebug     # APK: app/build/outputs/apk/debug/app-debug.apk
./gradlew installDebug                        # install on a connected device or emulator
```

`assembleRelease` makes a minified APK. It is signed with the debug key for now, so set up a real signing config before you distribute it.

## Layout

```
app/src/main/java/io/github/mauricekleindienst/bulwark/
├── data/jmap/JmapClient.kt   JMAP client (session, Mailbox/Email/Identity, send)
├── data/AccountStore.kt      credential storage (Android Keystore)
├── BulwarkApp.kt             holds the signed-in client
├── MainActivity.kt           navigation, mailto handling
└── ui/                       Compose screens: login, mail list, detail, composer
```

The unit tests in `app/src/test` run the client against OkHttp's MockWebServer. They cover the redirect and auth handling, query ordering, the send payload and error cases. They also check how reply drafts are built.

## Testing against a local server

For a plain-HTTP test server, the emulator can reach the host as `http://10.0.2.2:<port>`. The network security config allows cleartext only for `10.0.2.2` and `localhost`. Every other server has to use HTTPS.

## License

AGPL-3.0-only, the same as the rest of this repository (see `../LICENSE`). Distributing the app through an app store is covered by the additional permission in `../LICENSE`, provided the source is published. The app links to this source on its sign-in screen.
