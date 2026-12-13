# OplaynMap - Offline GNSS Navigator

A native Android app (Java, no Compose) for getting around with a map that keeps working without a connection. It shows your position from the phone's GNSS/GPS, lets you drop a pin and copy its coordinates, and draws a route to it.

The Gradle project is called `OfflineGnssNavigator`, the app label is "OplaynMap", and the package is `com.offlinegnss.navigator`.

> Early version (1.0.0). There are no automated tests yet, so expect rough edges.

## Features

- **Map and Satellite layers.** The street map uses the free [OpenFreeMap](https://openfreemap.org) vector style. Satellite uses [MapTiler](https://www.maptiler.com) imagery when you add your own key (see below).
- **Offline areas.** Pick a centre and a radius, then download that area to the phone. Tiles you have already viewed online are also kept in a 1 GB cache.
- **Live position.** Uses Google's fused location (GPS, Wi-Fi, cell and sensors) through Google Play services, and falls back to the platform GPS and network providers without it. A light filter steadies the position when standing still and ignores sudden jumps.
- **Pin with copyable coordinates.** Long-press the map to place a pin. Coordinates are shown as `latitude, longitude` (Google Maps order) with a copy button.
- **Routing.** A direct line to the pin works without any data. Street routing uses an on-device GraphHopper graph if you provide one, otherwise an online router after you agree to it.
- **Navigation mode.** Keeps the screen on, follows your heading, and asks before stopping.

## Offline area limits

| Layer | Radius | Zoom | Limit per download |
|---|---|---|---|
| Map (OpenFreeMap) | 1-50 km | 3 to 14 | 3,000 tiles, 50 MB |
| Satellite (MapTiler) | 1-10 km | 3 to 16 | 2,500 tiles, 400 MB |

Downloads only start when you tap the button, use at most 4 parallel requests, and send an identifying User-Agent, as the OpenFreeMap terms ask. The satellite download needs a MapTiler key, and the app only offers it while the Satellite layer is active.

## Requirements

- Android 8.0 or newer (minSdk 26; target and compile SDK 36)
- JDK 17 with `JAVA_HOME` set
- Android Studio with SDK Platform 36 and Build-Tools 36

## Build

1. Clone the repository and open the folder in Android Studio.
2. Let it sync (internet needed for Gradle dependencies).
3. Optional: add a MapTiler key (next section).
4. Connect a phone with USB debugging and press **Run**, or build from a terminal with a system Gradle: `gradle :app:assembleDebug`.

The repository does not include the Gradle wrapper scripts, so use Android Studio or your own Gradle install.

## Satellite layer (optional MapTiler key)

Create a free account at MapTiler and a key, then add one line to `local.properties` in the project root:

```properties
maptiler.key=YOUR_KEY_HERE
```

`local.properties` is listed in `.gitignore`. Never commit it.

- Without a key, the Satellite layer falls back to Esri World Imagery, online only. Satellite downloads are disabled.
- The key is compiled into the APK. Restrict it in the MapTiler dashboard and do not hand out APKs built with your own key.
- MapTiler's free plan is for non-commercial use, and bulk offline downloads are covered by MapTiler's own terms. Read them for your use case before enabling this.

## Offline street routing (optional)

The app looks for a prebuilt GraphHopper 8 graph in the app's external files folder, under `routing/`. If a graph is found, street routes are calculated on the device. The app does not build the graph for you, and this path is not documented or tested here yet.

Without a graph, street routing asks for consent and then calls the public OSRM demo server (`router.project-osrm.org`), which is meant for light, non-commercial use. If you decline, you get the direct line.

## Permissions and network use

- `ACCESS_FINE_LOCATION`, `ACCESS_COARSE_LOCATION`: your position.
- `INTERNET`, `ACCESS_NETWORK_STATE`: map tiles, satellite imagery, optional online routing, and downloads you start.

There are no accounts, and the dependency list has no analytics or advertising libraries. Downloaded areas stay on your device.

## Built with

MapLibre Android SDK 11.8.0, GraphHopper core 8.0, OkHttp 4.12.0, AndroidX AppCompat and Material Components, slf4j-android.

## Data credits

- Street map: [OpenFreeMap](https://openfreemap.org), [OpenMapTiles](https://openmaptiles.org), data (c) [OpenStreetMap contributors](https://www.openstreetmap.org/copyright).
- Satellite: (c) [MapTiler](https://www.maptiler.com/copyright/) with the sources listed there. Esri World Imagery for the no-key fallback, under Esri's terms.
- Routing: OSRM demo server, using OpenStreetMap data.

The map's attribution button must stay visible in the app.
