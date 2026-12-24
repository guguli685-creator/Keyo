<div align="center">

<img src="docs/keyo-logo.svg" width="112" height="112" alt="Keyo cat-ear key logo">

# Keyo

### A minimal local password vault

**Passwords, verification codes, cards, and passkeys — only on your phone, never in the cloud.**

By Su Wanqing

[![Android](https://img.shields.io/badge/Android-8.0%2B-3ddc84?style=flat-square&logo=android&logoColor=white)](#build)
[![Version](https://img.shields.io/badge/version-1.76-b83a5e?style=flat-square)](#download)
[![Java](https://img.shields.io/badge/Java-pure%20Java-f89820?style=flat-square&logo=openjdk&logoColor=white)](#project-layout)
[![License](https://img.shields.io/badge/license-MIT-blue?style=flat-square)](LICENSE)
[![Local first](https://img.shields.io/badge/data-local%20only-2ea44f?style=flat-square)](#privacy-and-network-use)

[简体中文](README.md) · **English**

[Download](#download) · [Features](#features) · [Security](#security-model) · [Privacy](#privacy-and-network-use) · [Build](#build)

</div>

---

## What is Keyo?

Keyo is a local password manager for Android. There is no account system and no server: all data is encrypted and stored on your phone. Moving to a new phone works through encrypted backup files or offline sync over your local Wi-Fi.

| Question | How Keyo handles it |
| --- | --- |
| Where is my data? | Only on your device, encrypted as a single vault file |
| Do I need an account? | No account system at all |
| Does it upload to a server? | No server, no cloud sync |
| How do I switch phones? | Export an encrypted backup, or sync offline on the same Wi-Fi |
| What if I forget the master password? | It cannot be recovered — that is the cost of local encryption. Keep it safe and back up regularly |

## Download

Get the latest APK from [Releases](https://github.com/guguli685-creator/Keyo/releases).

> [!NOTE]
> The current APK is published with a local debug signature, suitable for personal use and testing. Installing a newer version over the old one keeps your data; uninstalling deletes the on-device vault, so export a backup first.

## Features

| Module | What it does |
| --- | --- |
| 🔐 **Passwords** | Accounts, phone numbers, passwords, websites, multiple notes, folders, favorites, entry avatars |
| 🛡️ **Authenticator** | TOTP by QR scan, image, pasted `otpauth://` link, manual entry, Google migration codes, tap-a-link import |
| 🔑 **Passkeys** | Android 14+ system Credential Manager provider; private keys stay inside the encrypted vault |
| 💳 **Cards** | Bank and other cards, with scan-to-fill |
| ✨ **Generator** | Cryptographically secure random passwords; slide or double-tap to type the length |
| ⌨️ **Autofill** | System autofill with account/password/phone field detection, filled after verification |
| 📶 **Offline sync** | Two phones on the same Wi-Fi connect directly; QR pairing plus a confirmation code checked on both devices |
| 📦 **Import & export** | CSV / Bitwarden JSON, encrypted and plaintext kept separate; duplicate imports merge automatically |
| 🙈 **Hidden accounts** | Cards show names only, so screenshots are safe; the recents preview is masked too |

The UI is a hand-written Material 3 Expressive floating bar in pure Java. Dynamic color, dark mode, wallpaper-following icon color, four languages (Chinese / English / Japanese / Korean), and system font following are supported.

## Security model

```mermaid
flowchart LR
    A["Master password"] --> B["PBKDF2-HMAC-SHA256<br/>310,000 iterations"]
    B --> C["256-bit key"]
    C --> D["AES-256-GCM<br/>whole-vault encryption"]
    D --> E["Single vault file<br/>on your phone"]
```

- **Whole-vault encryption**: AES-256-GCM, not bound to the device key; your master password alone restores it on a new phone.
- **Encrypted export**: `.keyo` files use AES-128-GCM with a randomly generated, locked credential. The switch is off by default and must be turned on manually.
- **One credential, always verified**: the hidden credential lives only in Settings and auto-decrypts encrypted backups on import; it never appears in the password list.
- **Offline sync**: ephemeral ECDH P-256 plus a one-time QR secret, HKDF-derived session key, AES-256-GCM framing, private-network addresses only.
- **Passkeys**: private keys exist only inside the encrypted vault and are never shown or copied in the UI.
- **Randomness**: passwords, salts, IVs, and credentials all use the system `SecureRandom`.

> [!WARNING]
> Plaintext CSV / JSON exports contain passwords and passkey private keys — **they are as sensitive as the passwords themselves**. The `key` file inside a `Keyo-package.zip` recovery package is the same. Keep them safe, never send them to anyone, and never screenshot them.

## Privacy and network use

Keyo declares the normal `INTERNET` permission (no prompt when opening the app), but there are only three network cases:

| Scenario | Connects to | What is sent |
| --- | --- | --- |
| Offline sync | Another phone on the same Wi-Fi | Encrypted sync data, never through a server |
| Passkey verification | The target site's `assetlinks.json` | Reads a public verification file only; no vault data |
| Update check | Latest GitHub Release info | Reads the public version number only; pushes a reminder when a new version is out; no vault data |

There are no ads, analytics, crash reporting, or third-party SDKs phoning home.

## Known limitations

- Passkeys depend on the system Credential Manager and OEM behavior. Some builds (for example China-market HyperOS) may route native-app requests to their built-in password manager; Keyo cannot bypass system interception.
- No cloud backup, WebDAV, or KeePass `kdbx` support yet.
- No bank-card OCR yet.
- A forgotten master password cannot be recovered. There is no back door.

## Build

Requires JDK 17+, Android SDK platform 34, build-tools 34.0.0, Python 3, and curl or wget.

```bash
git clone https://github.com/guguli685-creator/Keyo.git
cd Keyo
export ANDROID_HOME="$HOME/Android/Sdk"  # adjust to your SDK path
bash build.sh
```

`build.sh` will:

1. Download pinned third-party dependencies from Maven Central / Google Maven into `libs/`, verifying SHA-256.
2. Package the APK manually with `aapt2`, `javac`, and `d8` — no Gradle.
3. Produce `passvault.apk` with a local debug signature.

Use your own keystore for releases. **Never commit signing keys.**

## Project layout

```text
Keyo/
├── src/com/jamie/passvault/   # All source code, pure Java, hand-written UI
├── res/                       # Android resources
├── assets/                    # Passkey privileged-browser allowlist, etc.
├── tests/                     # Offline test harnesses
├── docs/                      # README images and docs assets
├── build.sh                   # Manual build script
└── stable-ids.txt             # Pinned resource IDs, no drift between versions
```

## License

[MIT](LICENSE) © 2026 Su Wanqing

Third-party libraries and licenses: [THIRD_PARTY_NOTICES.md](THIRD_PARTY_NOTICES.md).
