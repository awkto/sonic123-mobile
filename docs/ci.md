# CI and releases (GitHub Actions)

`.github/workflows/build.yml` builds both games for Android and the web with the same `tools/` scripts the
build host uses. No game data is used or published.

## When it runs

| Trigger | What it does |
|---|---|
| push to `main`, pull request to `main` | compile check: both APKs and both web builds, kept as workflow artifacts for 7 days |
| tag `v*` | the same builds, release-signed and with the S3&K remastered soundtrack, attached to a GitHub Release (a tag with a `-`, e.g. `v0.4.0-rc1`, makes a pre-release) |
| `workflow_dispatch` | as a push (the button appears once the workflow is on `main`) |

Jobs (they run in parallel where they can):

- `rsdkv4-apk`: `tools/build-apk.sh` (release variant) -> `sonic123-s1s2-<versionName>.apk`
- `rsdkv4-web`: `tools/build-web.sh` -> `sonic123-s1s2-web-<versionName>.zip`
- `air-data`: `tools/air/build-linux.sh` + `tools/air/pack-data.sh` -> packed data packages and `scripts.bin`,
  handed to the next two jobs as a 1-day artifact
- `air-apk`: `AIR_PACKED=1 tools/air/build-apk.sh` -> `sonic123-s3k-<versionName>.apk`
- `air-web`: `AIR_PACKED=1 tools/air/build-web.sh` -> `sonic123-s3k-web-<versionName>.zip`
- `release` (tags only): creates the GitHub Release with the four files.

File names carry each app's own `versionName` (`android/app/build.gradle`, A.I.R.'s
`engines/air/Oxygen/sonic3air/build/_android/app/build.gradle`); builds that are not tags add `-<commit>`. Bump
`versionName` / `versionCode` of an app before tagging a release that changes it.

To keep artifacts small, non-tag builds leave the S3&K remastered soundtrack out (`AIR_REMASTER=0`: the APK
offers upstream's download, the web zip has no `audioremaster.bin`).

Caches: the Android NDK when the runner image lacks it (A.I.R. needs 29.0.14206865), Gradle, emsdk (with
emscripten's built ports, one cache per web job), ccache for every CMake build (Linux, emscripten, NDK), the
SDL/ogg/vorbis sources of the RSDKv4 Android build and the A.I.R. audio from `tools/fetch-air-audio.sh`.

## No game data

- S3&K: the compiled scripts (`scripts.bin`) used to need the ROM because the engine loads the ROM before it
  compiles the scripts. A compile-only run (`-dumpcppdefinitions`) now goes on with a blank ROM when it finds
  none (`GameLoader.cpp`, marked `sonic123`); the scripts do not depend on ROM content. `pack-data.sh` still uses
  the ROM when there is one.
- `tools/ci/guard-no-game-data.sh` fails the build if an APK, web build or the packed data contains `*.rsdk`,
  `SData.bin` / `UData.bin`, the ROM by name, or any 4 MiB file with the ROM's MD5.

## Signing

Both apps (`dev.awkto.sonic123`, `dev.awkto.sonic3air`) are signed with one release key. The Gradle builds read
`S123_KEYSTORE`, `S123_KEYSTORE_PASS`, `S123_KEY_ALIAS` (default `sonic123`) and `S123_KEY_PASS` as Gradle
properties or environment variables; without them release builds are signed with the debug key, as before.

In CI the key comes from the repository secrets `S123_KEYSTORE_B64` (base64 of the keystore), `S123_KEYSTORE_PASS`
and `S123_KEY_PASS`, and the repository variable `S123_KEY_ALIAS` (a variable, not a secret: Actions masks secret
values in the logs, and the alias is also the project's name). `tools/ci/check-apk.sh` verifies each APK and prints its signer; a tag build
fails unless it is signed with the release certificate (SHA-256 in `RELEASE_CERT_SHA256` in the workflow). Pull
requests from forks get no secrets and are debug-signed. The keystore and its passwords are kept outside the
repository; losing them means a new key, and every user has to uninstall and reinstall.

Switching from the earlier debug-signed builds to the release key: Android refuses to update an app signed with
a different key, so users uninstall the old debug-signed build once (back up saves first: S1/S2 keep them in the
app's storage, A.I.R. in `Android/data/dev.awkto.sonic3air/files/`), then install the release build. Later
releases update in place.
