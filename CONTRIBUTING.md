# Contributing

Issues and pull requests are welcome.

- **Never commit game data:** no `Data.rsdk`, ROMs, `SData.bin` / `UData.bin`, or art, music or
  screenshots taken from the games, and don't attach them to issues or pull requests either. Test output goes
  to `shots/`, which is ignored; CI (`tools/ci/guard-no-game-data.sh --repo`) fails if anything lands there.
- Mark every change inside `engines/` with a `sonic123` comment so it is easy to find and to send upstream.
- New files we write carry `SPDX-License-Identifier: MIT`. Changes inside an engine fall under that
  engine's licence (see [NOTICE.md](NOTICE.md)).
- Keep host-specific settings (build hosts, download mirrors, signing keys) out of the repository: they go
  in gitignored files (`tools/.remote-host`, `tools/deploy.env`) or CI secrets.
- Features should work in both the Android app and the web builds where that makes sense; the engine notes
  in `docs/` describe how each feature is wired up and tested.
- RSDKv4 builds keep `RETRO_DISABLE_PLUS=ON` (required by the decompilation licence).
- New third-party code that ends up in a build: add its licence text to `tools/licences.txt` (shown in the app under
  Settings > Licences & source and shipped in the web zips).
- CI runs on forks without any secrets (debug-signed APK, soundtrack from upstream only), so a pull request can be
  checked from your own fork.
