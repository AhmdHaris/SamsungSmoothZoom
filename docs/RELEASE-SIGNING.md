# Release APK signing

The project has two build variants with the same application ID (`dev.haris.smoothzoom`):

- Debug: signed automatically with the Android debug key; intended for development and diagnosis.
- Release: signed only when a valid `signing.properties` and keystore are present; intended for distribution.

The build scripts always build Debug. They build and copy Release only when `signing.properties` exists. Gradle rejects an incomplete signing file or a missing keystore. The scripts never publish an unsigned Release artifact under the user-facing filename.

## Create the release keystore once

Run this from the project root on a trusted computer with JDK installed:

```bash
mkdir -p .signing
keytool -genkeypair -v \
  -keystore .signing/SamsungSmoothZoom-release.jks \
  -storetype JKS \
  -alias samsung-smooth-zoom \
  -keyalg RSA -keysize 3072 -validity 10000
```

Follow the interactive prompts. Keep the keystore password and key password private. Do not send the keystore or passwords in chat, commit them to Git, or include them in a source ZIP.

Copy `signing.properties.example` to `signing.properties`, then fill in the exact values used above. Do not commit `signing.properties`.

Windows PowerShell example:

```powershell
Copy-Item signing.properties.example signing.properties
```

## Build

- Windows: `BUILD-WINDOWS.bat`
- Linux/macOS: `./build.sh`

Expected outputs in `dist/`:

- `SamsungSmoothZoom-v0.5.6-material-container-delete-alert-debug.apk`
- `SamsungSmoothZoom-v0.5.6-material-container-delete-alert-release.apk` (only when signing is configured)

## Critical update compatibility

Both variants currently use the same application ID. The debug key and release keystore are different signing identities. Android will reject an in-place update when the installed app has a different signer. Install one variant at a time, and export the app configuration JSON before switching signing identities. Saved profiles and settings live in the app's private data and are removed by uninstalling the old signed variant.

The release keystore must be backed up in at least two secure locations. Future release updates must use the exact same keystore and key alias. Losing the key prevents normal in-place updates signed with that identity.

The source archive contains only `signing.properties.example`; it never contains the real keystore or secrets.
