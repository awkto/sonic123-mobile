# sonic123-mobile: plan

Mobile builds of Sonic 1, Sonic 2 and Sonic 3 & Knuckles, with the same mobile features as our
Sonic CD (`awkto/sonic-cd-timeflash`, RSDKv3) and Sonic Mania (`awkto/sonicmania-mobile`, RSDKv5) apps,
plus new ones. Each phase item below is tracked as one issue.

## Engines (decided)

| Game | Engine | Game data (user supplied, never committed) |
|---|---|---|
| Sonic 1 (2013 remaster) | RSDKv4 decomp (`engines/rsdkv4`, upstream RSDKModding/RSDKv4-Decompilation @ af95198) | `Data.rsdk` from Sonic1Mobile (md5 150e44df…) |
| Sonic 2 (2013 remaster) | RSDKv4 decomp, same engine build | `Data.rsdk` from Sonic2Absolute (md5 7c638025…) |
| Sonic 3 & Knuckles | Sonic 3 A.I.R. / Oxygen engine (`engines/air`, upstream Eukaryot/sonic3air v26.03.28.0-stable @ 29cf83c, GPL-3.0) | `Sonic_Knuckles_wSonic3.bin` ROM (md5 cfcc6924…) |

Why not RSDK for Sonic 3: there is no public RSDK version of Sonic 3 (Origins' engine is not decompiled).
A.I.R. is open source, maintained, already has an Android target (`Oxygen/sonic3air/build/_android`) and
runs from the ROM, and it is widescreen-native.

Not used: Sonic 1 Forever / Sonic 2 Absolute engines (closed fan engines, `forever.data` / `absolute.data`
need them). Their extras are out of scope; only the vanilla `Data.rsdk` inside the zips is used.
The A.I.R. remastered audio (129 MB, `Oxygen/sonic3air/data/audio`) is not vendored; `tools/fetch-air-audio.sh`
pulls it from the pinned upstream tag at build time.

Two engines means two native libraries. Target is **one APK** ("Sonic Classics") with a native launcher
(S1 / S2 / S3&K), each game in its own activity/process. Decided 2026-12-01: one app. Phase 1 may produce two APKs first; merging is phase 1c.

## Repo layout

```
engines/rsdkv4/   vendored RSDKv4 decomp (our changes marked // sonic123)
engines/air/      vendored sonic3air source (no remastered audio)
android/          the app (launcher + both engines) — created in phase 1
mods/             RSDKv4 script mods (txt scripts via the decomp mod loader) and A.I.R. lemonscript mods
tools/            build, droplet and test scripts
game/             local game data (gitignored)
```

## Rules

- Never commit game data (Data.rsdk, ROM, extracted assets, SData.bin). Apps import the user's own files.
- Heavy builds and emulator tests run on a separate build host, not on the developer machine.
- No personal names, hostnames, server FQDNs, IPs or local paths in the repo (it goes public later).
  Host-specific settings live in gitignored files (`tools/.remote-host`, `tools/deploy.env`).
- Commits are authored as `Dr Awktopus <awkto@outlook.com>`.
- Reuse code from the sister projects where it fits (read only there):
  - the Sonic CD app (RSDKv3, closest to v4): zoom, skip, fast-forward,
    map overlay, native slot screen, touch controls, Android project, CI release workflow.
  - the Sonic Mania app (RSDKv5): portrait touch menus (MobileMenu), MapViewer, intro skip.
- New files we write: MIT + `SPDX-License-Identifier: MIT`. Engine code keeps upstream licenses
  (decomp licence for RSDKv4, GPL-3.0 for A.I.R. — so the A.I.R. part of the app ships its source).

## Phases

### Phase 1 — core games running (no extras)
- **1a** S1 + S2 on RSDKv4: Linux build boots both, then Android APK with data import (pick Data.rsdk via
  SAF, copy into app storage), default on-screen touch controls from upstream, landscape. Verified on
  emulator: title → Green Hill 1 / Emerald Hill 1, sound, save.
- **1b** S3&K on A.I.R.: Linux build boots with the ROM, then the Android build with ROM import.
  Verified: title → Angel Island 1, audio (remastered + emulated), save.
- **1c** One APK with a launcher for the three games (or decide to keep separate apps). Done with 2e: one app "Sonic Classics"
  (`dev.awkto.sonic123`), both engines on one SDL2, each in its own process, see docs/android.md.
- **1d** CI: GitHub Actions builds the APK and both web builds on every push / PR, and a GitHub Release on `v*` tags
  (`docs/ci.md`).

### Phase 2 — mobile baseline (ported from timeflash / mania)
- **2a** Touch controls: portrait (game on top, controls below) + landscape overlay, layout/size/opacity/vibration settings, gamepad auto-hide.
- **2b** Fast-forward button (hold / toggle, speed setting).
- **2c** Zoom levels (button + setting; zoom out in stages only).
- **2d** Skip end-of-level waiting (score tally, sign post, capsule, special stage results).
- **2e** Native touch menus + save slots. Decide: re-layout the original menus (Mania approach) vs our own
  native screens (timeflash slot screen). A.I.R. already has its own menus; needs touch-first layout.
  Decided 2026-12-01: one unified native portrait menu for all games (approved game-styled mockup): Games (cards or
  carousel, Continue), 4 save slots per game + No save mapped onto each engine's own saves, "Who's playing?" straight into the
  act, pause sheet instead of the games' pause menus, Extras (intros, start at any act), shared Settings; five entries: Sonic 1,
  Sonic 2, Sonic 3 & Knuckles, Sonic 3 (ends after Launch Base), Sonic & Knuckles (from Mushroom Hill). Art only from the
  player's own data at runtime. See docs/android.md.
- **2f** Dynamic map view: full-act map with live player position + map viewer (port from timeflash
  RSDKv3 map / mania MapViewer.cpp + MapOverlayView.java; A.I.R. needs its own plane/sprite capture).
  S1/S2: done (#10, docs/rsdkv4.md "Level map"): like the reference apps the map pauses the game; the player's position is
  the live one when it opens.

### Phase 3 — new features
- **3a** Speedrun mode: on-screen IGT/RTA timer, splits per act with personal bests, quick reset to act start,
  practice level select, optional autosplitter-style log.
- **3b** Sidekick switch (Sonic + Tails): swap control to Tails; Sonic becomes AI-driven or stands still
  (setting); camera follows the controlled character.
- **3c** Ghost replays + racing against ghosts (stretch, builds on 3a): record per-frame position/animation,
  draw a translucent ghost of the PB (or a chosen run), save/load ghost files.
- **3d** Metal Sonic as a playable character in Sonic 1, 2, 3 and Knuckles, with one shared moveset and
  feel (tweakable in settings). Open: sprite source (no game here has a full playable Metal Sonic sheet;
  options are user-supplied sprite packs, runtime extraction from the user's Mania/CD data, or an
  existing A.I.R. Metal Sonic mod), and making the physics match across RSDKv4 and A.I.R.
  Decided 2026-12-01: the user will find Metal Sonic mods to use as the baseline. Not now.

### Phase 4 — release
- Public repo cleanup (as timeflash: author rewrite, scrub private refs, README, licences), GitHub Pages / web builds if wanted.

## Web builds
Every feature ships in both the Android app and a WebAssembly build. The web build plays wide (landscape,
keyboard/gamepad) and does not mimic the Android portrait layout, but has the same features, so changes can be
play-tested in a browser right away. RSDKv4 needs an Emscripten port (pattern: our RSDKv3/v5 web builds);
A.I.R. has an upstream `build/_emscripten` target.
