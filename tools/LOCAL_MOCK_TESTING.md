# Local mock OSM server testing

This folder contains a temporary, PC-local mock of the OSM services used by
RunTime's corridor creation flow:

- `local_osm_mock_server.py` serves synthetic Nominatim, OSRM and Overpass
  responses with clearly marked `Runtime Mock ...` places/stops.
- It is a development/testing tool only. It is not part of the Android app,
  is not shipped in the APK, and does not change release networking.

## Start the local mock flow

Terminal 1 — start the local server:

```powershell
python -u tools\local_osm_mock_server.py --port 8080
```

Terminal 2 — expose PC port 8080 to the phone and install a debug build that
points RunTime at the local mock server:

```powershell
adb reverse tcp:8080 tcp:8080
.\gradlew.bat assembleDebug "-PruntimeLocalOsmBaseUrl=http://127.0.0.1:8080" --no-configuration-cache
adb install -r app\build\outputs\apk\debug\app-debug.apk
```

The debug endpoint override is only enabled when
`-PruntimeLocalOsmBaseUrl=...` is passed. Normal debug/release builds continue
to use the production HTTPS endpoints.

## Manual test on the phone

1. Open RunTime and tap **Add route**.
2. Search origin with `origin`, then pick **Runtime Mock Origin Stand**.
3. Search destination with `destination`, then pick **Runtime Mock Destination Stand**.
4. Tap **Fetch corridor**.
   - The ordered stops preview should list origin, mid junction and destination.
   - Overpass runs as two POSTs: primary tagged-stop discovery, then stop-area
     relation enrichment. The enrichment response includes a platform member
     and an unqualified address member; the platform is eligible for matching,
     while the unrelated address node is ignored.
   - The mock server terminal labels primary and enrichment requests separately.
5. Optionally tap **Add bus (optional)**, enter a bus name, choose a service
   class, and tap **Save bus to corridor**.
6. Tap **Save corridor** and return to Home.
   - The saved corridor is stored in local Room SQLite with its stops, route,
     bus and `bus_routes` link.

Useful fixture searches:

| Search text | Result |
| --- | --- |
| `origin` | Runtime Mock Origin Stand |
| `destination` | Runtime Mock Destination Stand |
| `junction` or `mid` | Runtime Mock Mid Junction |
| anything else | all three synthetic places |

To simulate enrichment failing after primary discovery succeeds, start the
server with an HTTP 200 Overpass remark:

```powershell
python -u tools\local_osm_mock_server.py --port 8080 --overpass-enrichment-remark "runtime error: database unavailable"
```

The app should retain the directly tagged primary stops and show an explicit
warning that stop-area enrichment failed.

## Inspect phone live logs

```powershell
adb logcat -c
$appPid = (adb shell pidof com.titandev.runtime).Trim()
adb logcat --pid=$appPid
```

Or filter important lines:

```powershell
adb logcat | Select-String -Pattern "FATAL|AndroidRuntime|AddCorridor|SQLite|Room|Exception|Error"
```

## Restore normal device build

Stop the mock build and restore the production-endpoint debug APK after testing:

```powershell
adb reverse --remove tcp:8080
.\gradlew.bat assembleDebug --no-configuration-cache
adb install -r app\build\outputs\apk\debug\app-debug.apk
```

Then press `Ctrl+C` in the server terminal.

Saved mock corridors remain in the app database until removed. If you want to
keep the real device data untouched, back up the app data first or test on a
separate/secondary profile/device.
