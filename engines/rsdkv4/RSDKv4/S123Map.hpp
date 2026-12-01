#ifndef S123MAP_H
#define S123MAP_H
// sonic123: level map (#10), see S123Map.cpp. Engine hooks; the C API (s123_map_*) is declared in the .cpp.

#if !RETRO_USE_ORIGINAL_CODE
extern bool s123MapCapturing; // the map is drawing objects / the backdrop: no sounds, private random numbers, no add / sub ink

bool S123_MapFrame();                       // RetroEngine::Run, start of a frame: true = parked (the map is open), skip the frame
int S123_MapRand();                         // FUNC_RAND while capturing
void S123_RequestMap();                     // a gamepad button (PadMap) asks the platform to open the map (web)
bool S123_MapParseArgument(const char *a);  // s123maptest=<frames>[:exit] (self test), see S123Map.cpp
void S123_MapStageStarted();                // after a stage load
#endif

#endif
