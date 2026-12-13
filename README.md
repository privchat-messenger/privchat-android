# PrivChat Messenger — Android

The Android app of **PrivChat Messenger** (<https://privchat.wiki>): end-to-end encrypted,
peer-to-peer messaging over Tor, with no accounts.

| folder | what it is |
|---|---|
| `app/src/main/java/` | the app: interface, services, Android-specific storage and transports |
| `app/src/main/res/`, `app/src/main/assets/` | resources and the third-party licence notice |
| `app/src/main/AndroidManifest.xml` | permissions and components |
| `app/proguard-rules.pro` | what the shrinker keeps |

It is built on top of `privchat-core`.

This snapshot corresponds to **Android 2.36.1 (build 109), desktop 1.28.0, iPhone 1.6.1 (55) and PrivChat Live 1.28.0**.

## The other repositories

- `privchat-core` — the shared core, for every platform: cryptography, protocol, storage, transports
- `privchat-desktop` — the desktop app (Windows, Linux, macOS) and the interface, which the iPhone app also uses
- `privchat-ios` — the iPhone app shell (Swift entry point, screen-sharing extension, resources)
- `privchat-bot` — the bot daemon
- `privchat-native` — the native libraries (Tor, cryptography, camera, voice, wallet)
- `privchat-live` — PrivChat Live, the bootable USB system

Every repository keeps the paths of the single source tree they come from, so
they can be laid over one another.

## What is not here

These repositories are published so that the code can be **read and
audited**. They contain the code that ends up in the published binaries and
nothing else: no tests, no build or packaging scripts, no signing material, no
internal documents. Each is a snapshot published with every release, without
development history.

Comments are written in Spanish.

## Licence

Copyright © SecureAudit. Developed by David Fdez Segoviano.

This program is free software: you can redistribute it and/or modify it under
the terms of the GNU General Public License as published by the Free Software
Foundation, either version 3 of the License, or (at your option) any later
version. See [`LICENSE`](LICENSE).

Third-party components keep their own licences; the full notice is shipped
inside each app.

The name "PrivChat Messenger" and the logo are not covered by that licence.

## Security

See [`SECURITY.md`](SECURITY.md).
