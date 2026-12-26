# MahsaNG Bridge

**MahsaNG Bridge** is an Android companion app that captures configuration responses returned by the MahsaNG app and saves their links locally. It provides copy, per-item delete, clear-all, and text-file export actions.

> This is an independent community project. It is not affiliated with or supported by MahsaNG. It does not provide VPN service or server subscriptions.

![MahsaNG Bridge app icon](docs/app-icon-preview.png)

## Features

- Capture every `Get Config` response while recording is active.
- Decode supported JSON or encrypted configuration responses.
- Keep results from repeated requests and deduplicate by the full configuration URL.
- Copy one link or all saved links.
- Export links to a user-selected text file.
- Delete one item or clear the complete list.
- Keep the capture database inside the app's private storage.
- Stop capture from the app screen or the persistent notification.

## How it works

```mermaid
flowchart LR
    M[MahsaNG] -->|HTTP proxy on 127.0.0.1:10809| B[MahsaNG Bridge]
    B -->|Other hosts: tunnel CONNECT| I[Internet]
    B -->|mahsaserver.com: forward request over TLS| S[MahsaNG server]
    S -->|config_fetch response| B
    B -->|decode and parse links| D[(Private app database)]
    D --> C[Copy or export]
```

Bridge listens only on `127.0.0.1:10809`. For HTTPS requests to `mahsaserver.com` and its subdomains, it terminates the local proxy TLS connection, forwards the request to the upstream server over TLS, and inspects the response body only when the request path contains `config_fetch`. Other HTTPS `CONNECT` requests are tunneled without inspecting their contents. Plain HTTP proxy requests are forwarded normally.

The upstream response decoder accepts a JSON body or a Base64-encoded AES-CBC payload, then reads configuration URLs from `configs` or `data.configs`. Results are stored in the app's private SQLite database. A matching URL updates its alias and hash instead of creating a second row.

## Install and use

1. Install and open MahsaNG Bridge.
2. Tap **شروع ضبط** (Start capture). Keep the persistent notification visible while recording.
3. In MahsaNG, set its HTTP proxy to `127.0.0.1` with port `10809`.
4. Open MahsaNG and tap **Get Config**. Repeat the request as needed; new results are added to the existing list.
5. Return to Bridge to copy an individual link, copy all links, or export them as `MahsaNG-configs.txt`.
6. Tap **توقف** (Stop) when finished.

The same local port cannot be used by another proxy at the same time. Stop other local proxy services if Bridge reports that the port is occupied.

## Build from source

### Requirements

- JDK 17
- Android SDK Platform 35
- Android SDK Build Tools 35.0.0
- Android Gradle Plugin 8.13.0 (resolved by Gradle)

### Build a debug APK

On Windows:

```powershell
./gradlew.bat assembleDebug
```

On macOS or Linux:

```sh
./gradlew assembleDebug
```

The APK is written to `app/build/outputs/apk/debug/app-debug.apk`. If `app/signing.properties` is absent, Gradle uses the standard local Android debug key. To update an already installed copy, that copy must have been signed with the same key used for the new APK.

### Optional local signing configuration

To use a private beta keystore, copy `app/signing.properties.example` to `app/signing.properties`, set its values, and place the keystore at the path in `storeFile`. Both files are ignored by Git. Never commit a keystore or real passwords.

## Troubleshooting

| Symptom | What to check |
| --- | --- |
| Capture cannot start | Another local proxy may already own port `10809`. Stop it, then start capture again. |
| Get Config returns but Bridge stays empty | Confirm MahsaNG uses the HTTP proxy `127.0.0.1:10809`, then try one new request while recording is active. |
| Bridge reports a decode error | The upstream response format may have changed. Check the Bridge status and update the decoder for the new response format. |
| Requests fail while another VPN or proxy is enabled | The capture proxy opens its own upstream connection using Android's active network route. Check that the route can reach `mahsaserver.com`. |
| Android cannot install an update | Android requires the new APK to use the same signing certificate as the installed copy. Use the same private signing key or remove the old app before installing a differently signed build. |

## Privacy and security

- Captured URLs are sensitive: they may contain credentials or grant access to a VPN endpoint. Share exported files carefully.
- Bridge stores captured links in app-private storage and does not upload them to a project server.
- The local capture listener is bound to loopback and is not exposed to the LAN.
- Gradle generates a self-signed PKCS#12 certificate for the local capture proxy during each clean build. It is not a public certificate authority and must not be used for unrelated services.
- The response format is reverse engineered and may change without notice. Use this app only with configurations you are authorized to access.

## Project status

Current app version: **0.2.6**. Public source is available for inspection; no project license has been selected yet.
