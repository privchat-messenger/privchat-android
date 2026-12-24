# PrivChat Messenger — Android

The Android app of **PrivChat Messenger** (<https://privchat.wiki>): end-to-end encrypted,
peer-to-peer messaging over Tor, with no accounts.

| path | what it is |
|---|---|
| `app/src/main/java/` | the app: interface, services, Android-specific storage and transports |
| `app/src/main/res/`, `app/src/main/assets/` | resources and the third-party licence notice |
| `app/src/main/AndroidManifest.xml` | permissions and components |
| `app/src/test/`, `app/src/androidTest/` | unit tests and tests that run on a device |
| `app/src/debug/` | demo data, only in debug builds |
| `app/build.gradle.kts`, `app/proguard-rules.pro` | the build and what the shrinker keeps |
| [`CHANGELOG.md`](CHANGELOG.md) | what changed in each version |

It is built on top of `privchat-core`.

## Install it

- [Google Play](https://play.google.com/store/apps/details?id=es.secureaudit.privchat)
- The APK attached to each release, or from <https://privchat.wiki/download>
- Our own F-Droid repository: `https://privchat.wiki/fdroid/repo`

The APK and the F-Droid repository are signed with the same key. Its SHA-256
fingerprint, which your F-Droid client shows when you add the repository, is:

```
D65DE246C962E29F3C857A858576865C61344EEA13D88EBD2953F21B6D33AD0E
```

Google Play signs its copy with another key, so that one and these two cannot
update each other.

This snapshot corresponds to **Android 2.37.0 (build 112), desktop 1.29.0, iPhone 1.7.0 (57) and PrivChat Live 1.29.0**.

## Build it

The build lives in `privchat-core`:

```bash
git clone https://codeberg.org/privchat-messenger/privchat-core PrivChat
cd PrivChat
./get-sources.sh all
```

`get-sources.sh` lays the other repositories over it, each in its own place in
the source tree. [`BUILDING.md`](https://codeberg.org/privchat-messenger/privchat-core/src/branch/main/BUILDING.md)
has the steps for each platform, the native libraries and the tests.

## The other repositories

- `privchat-core` — the shared core for every platform (cryptography, protocol, storage, transports) and the build itself
- `privchat-desktop` — the desktop app (Windows, Linux, macOS) and the interface, which the iPhone app also uses
- `privchat-ios` — the iPhone app shell (Swift entry point, screen-sharing extension, resources, Xcode project)
- `privchat-bot` — the bot daemon
- `privchat-native` — the native libraries (Tor, cryptography, camera, voice, wallet)
- `privchat-live` — PrivChat Live, the bootable USB system

Every repository gets one snapshot per release. Comments and names in the code
are in Spanish.

## Documentation

- [Architecture](https://codeberg.org/privchat-messenger/privchat-core/src/branch/main/docs/ARCHITECTURE.md)
- [Protocol](https://codeberg.org/privchat-messenger/privchat-core/src/branch/main/docs/PROTOCOL.md)
- [How to contribute](CONTRIBUTING.md)
- [Security policy](SECURITY.md)

## Licence

Copyright © SecureAudit. Developed by David Fdez Segoviano.

This program is free software: you can redistribute it and/or modify it under
the terms of the GNU General Public License as published by the Free Software
Foundation, either version 3 of the License, or (at your option) any later
version. See [`LICENSE`](LICENSE).

Third-party components keep their own licences; the full notice is shipped
inside each app.

The name "PrivChat Messenger" and the logo are not covered by that licence. If
you distribute a modified version, give it another name and icon.
