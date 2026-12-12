#!/bin/sh
# Plain-Java host test of the menu's data classes (no Android, no game data): MiniJson, PlayModes, SlotConfig, EngineStart,
# AirSlotFile, S3kSlots (the Sonic 3 & Knuckles save migration). Usage: tools/host-test.sh
set -e
cd "$(dirname "$0")/.."
M=android/common/src/dev/awkto/sonic123/menu
OUT=$(mktemp -d)
javac -d "$OUT" $M/MiniJson.java $M/PlayModes.java $M/SlotConfig.java $M/EngineStart.java $M/AirSlotFile.java $M/S3kSlots.java $M/CdSlots.java $M/LaunchPick.java $M/LauncherPolicy.java \
  android/common/test/dev/awkto/sonic123/menu/HostTest.java
java -cp "$OUT" dev.awkto.sonic123.menu.HostTest
rm -rf "$OUT"
