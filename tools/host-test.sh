#!/bin/sh
# Plain-Java host test of the menu's data classes (no Android, no game data): MiniJson, PlayModes, SlotConfig, EngineStart,
# AirSlotFile, S3kSlots (the Sonic 3 & Knuckles save migration). Usage: tools/host-test.sh
set -e
cd "$(dirname "$0")/.."
M=android/common/src/dev/awkto/sonic123/menu
OUT=$(mktemp -d)
javac -d "$OUT" $M/MiniJson.java $M/PlayModes.java $M/SlotConfig.java $M/EngineStart.java $M/AirSlotFile.java $M/S3kSlots.java $M/CdSlots.java $M/LaunchPick.java $M/LauncherPolicy.java $M/ScopePaths.java $M/IntroStart.java $M/S3kModes.java $M/BossZoom.java $M/S3Addon.java $M/ManiaSwap.java \
  android/common/test/dev/awkto/sonic123/menu/HostTest.java
java -cp "$OUT" dev.awkto.sonic123.menu.HostTest
rm -rf "$OUT"

# Sonic 1 / Sonic 2 menu art extractor (games/rsdk4art): codec checks always; extraction and comparison with reference pictures only
# when RSDK4ART_S1_DATA / RSDK4ART_S2_DATA (paths of Data.rsdk) and optionally RSDK4ART_S1_REF / RSDK4ART_S2_REF are set (skips otherwise).
OUT=$(mktemp -d)
javac -d "$OUT" android/common/src/dev/awkto/sonic123/menu/RsdkPack.java android/games/rsdk4art/src/dev/awkto/sonic123/rsdk4art/*.java \
  android/games/rsdk4art/test/dev/awkto/sonic123/rsdk4art/Rsdk4ArtHostTest.java
java -Xmx1500m -cp "$OUT" dev.awkto.sonic123.rsdk4art.Rsdk4ArtHostTest
rm -rf "$OUT"
