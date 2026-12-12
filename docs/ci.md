# CI and releases (GitHub Actions)

`.github/workflows/build.yml` builds the Sonic Classics app (one APK, both engines, `docs/android.md`) and the two
web builds with the same `tools/` scripts the build host uses. No game data is used or published.

## When it runs

| Trigger | What it does |
|---|---|
| push to `main`, pull request to `main` | compile check: the APK and both web builds, kept as workflow artifacts for 7 days |
| tag `v*` | the same builds, release-signed when the signing secrets are there, attached to a GitHub Release (no remastered soundtrack in any of them) (a tag with a `-`, e.g. `v0.4.0-rc1`, makes a pre-release) |
| `workflow_dispatch` | as a push (the button appears once the workflow is on `main`) |

Jobs (they run in parallel where they can):

- `guard`: `tools/ci/guard-no-game-data.sh --repo`: no game data among the tracked files, no screenshots under `shots/`

- `air-data`: `tools/air/build-linux.sh` + `tools/air/pack-data.sh` -> A.I.R.'s packed data packages and `scripts.bin`,
  handed to the APK and A.I.R. web jobs as a 1-day artifact
- `apk`: `AIR_PACKED=<that data> tools/build-apk.sh` (release variant, arm64-v8a only, no remastered soundtrack) -> `sonic-classics-<versionName>.apk`
- `skapp`: `AIR_PACKED=<that data> tools/build-skapp.sh` -> `sonicknuckles-<versionName>.apk`, the standalone Sonic & Knuckles app (`android/skapp`, its own
  `versionName`), signed like the Sonic Classics APK and attached to the release
- `s3app`: `AIR_PACKED=<that data> tools/build-s3app.sh` -> `sonic3-<versionName>.apk`, the standalone Sonic 3 app (`android/s3app`, its own
  `versionName`), signed like the Sonic Classics APK and attached to the release
- `rsdkv4-web`: `tools/build-web.sh` -> `sonic-classics-s1s2-web-<versionName>.zip`
- `air-web`: `AIR_PACKED=<that data> AIR_REMASTER=0 tools/air/build-web.sh` -> `sonic-classics-s3k-web-<versionName>.zip`
- both web zips get `licences/` (`tools/ci/add-licences.sh`: the texts listed in `tools/licences.txt` and `SOURCE.txt`
  with the repository URL, at the tag for releases); the APK has the same texts as assets, shown under
  Settings > Licences & source
- `release` (tags only): creates the GitHub Release with the three files.

File names carry the app's `versionName` (`android/app/build.gradle`); builds that are not tags add `-<commit>`. Bump
`versionName` / `versionCode` before tagging a release. The standalone A.I.R. app (`tools/air/build-apk.sh`,
`dev.awkto.sonic3air`) is superseded by Sonic Classics and not built in CI.

No build has A.I.R.'s remastered soundtrack (`AIR_REMASTER=0`; the APK from 1.0.0-beta6, the web zips from the first public release,
tags too): the app's Extras tab downloads it (from sonic3air.org, plus the mirrors in the optional `S123_SOUNDTRACK_MIRRORS`
secret; the build only logs how many there are), the S3&K web page leaves it to A.I.R.'s own download in its options, else the original music plays. The guard
fails on an `audioremaster.bin` in any output.

## Forks

The workflow runs without any of our secrets or variables:

- no signing secrets: the APK is signed with the debug key and named `...-debugsigned.apk`, with a warning (tags too:
  the release then says so in its notes). `RELEASE_CERT_SHA256` is only enforced for this repository, or for a fork that
  sets its own certificate digest in the repository variable `S123_RELEASE_CERT_SHA256`, and only for builds signed with
  the secrets.
- no `S123_SOUNDTRACK_MIRRORS`: the app downloads the soundtrack from sonic3air.org only.
- `S123_SOURCE_URL` (Settings > Licences & source, the web zips' `SOURCE.txt`) is the repository being built.

Caches: the Android NDK when the runner image lacks it (29.0.14206865), Gradle, emsdk (with
emscripten's built ports, one cache per web job), ccache for every CMake build (Linux, emscripten, NDK), the
SDL/ogg/vorbis sources of the RSDKv4 Android build and the A.I.R. audio from `tools/fetch-air-audio.sh`.

## No game data

- S3&K: the compiled scripts (`scripts.bin`) used to need the ROM because the engine loads the ROM before it
  compiles the scripts. A compile-only run (`-dumpcppdefinitions`) now goes on with a blank ROM when it finds
  none (`GameLoader.cpp`, marked `sonic123`). Verified: `scripts.bin` packed with the real ROM and without one are
  byte-identical. `pack-data.sh` still uses
  the ROM when there is one.
- `tools/ci/guard-no-game-data.sh` fails the build if an APK, web build or the packed data contains `*.rsdk`,
  any file with the RSDK pack magic (`RSDKv`), files extracted from a data pack (`Data/Game/GameConfig.bin`,
  `Data/Stages/`, `Data/Sprites/`, `Data/Music/`, ...), `SData.bin` / `UData.bin`, the ROM by name, any 4 MiB file with
  the ROM's MD5, any file with a Mega Drive header, the S3&K ROM header inside any larger file (e.g. the web build's
  `.data` package), or `audioremaster.bin`. With `--repo` it checks the tracked files and that nothing is committed
  under `shots/` (test screenshots show game graphics; they stay local).

## Signing

One release key signs Sonic Classics (`dev.awkto.sonic123`; the standalone A.I.R. app `dev.awkto.sonic3air` uses the
same key when built with it). The Gradle builds read
`S123_KEYSTORE`, `S123_KEYSTORE_PASS`, `S123_KEY_ALIAS` (default `sonic123`) and `S123_KEY_PASS` as Gradle
properties or environment variables; without them release builds are signed with the debug key, as before.

In CI the key comes from the repository secrets `S123_KEYSTORE_B64` (base64 of the keystore), `S123_KEYSTORE_PASS`
and `S123_KEY_PASS`, and the repository variable `S123_KEY_ALIAS` (a variable, not a secret: Actions masks secret
values in the logs, and the alias is also the project's name). `tools/ci/check-apk.sh` verifies each APK and prints its signer; a tag build
signed with the secrets fails unless it carries the release certificate (SHA-256 in `RELEASE_CERT_SHA256` in the
workflow). Pull requests from forks get no secrets and are debug-signed. The keystore and its passwords are kept outside the
repository; losing them means a new key, and every user has to uninstall and reinstall.

Switching from the earlier debug-signed builds to the release key: Android refuses to update an app signed with
a different key, so a debug-signed install of `dev.awkto.sonic123` has to be uninstalled once (this deletes its
imported data and saves; back up `SData.bin` first if needed), then the release build installed. Later releases
update in place.
