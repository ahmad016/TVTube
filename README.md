# TVTube

A small personal Android TV app: a full-screen WebView of the TV web interface
with a local ad-stripping script (`app/src/main/assets/adstrip.js`).

## Updating

- **App changes:** bump `versionCode`/`versionName` in `version.properties` and
  write what changed in `CHANGELOG.txt`. Push to `main`. Installed apps show an
  "Update available" popup.
- **Ad script only:** edit `app/src/main/assets/adstrip.js`, bump the number in
  `adstrip.version`, push. Installed apps pick it up silently on next launch.

Every push to `main` builds a signed APK and publishes the latest release
(`.github/workflows/release.yml`). The app reads
`https://github.com/ahmad016/TVTube/releases/latest/download/`.

## Signing

Releases are signed with `signing/tvtube.jks` (kept in the repo so builds are
fully automatic). Every update must use the same key or Android refuses to
install it. Backup: `~/Developer/MyTube/tvtube-signing/` on the owner's Mac.

## Local builds

Debug builds check `http://10.0.2.2:8765/` (a local test server on the Mac,
as seen from the emulator) instead of GitHub.
