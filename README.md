# Offline GNSS Navigator — native Android Java

This is a standalone Android Java port of the offline Philippines map. It does not use Expo Go or React Native.

## Included behaviour

- MapLibre vector map supplied from a local `philippines.mbtiles` file.
- GNSS/GPS permission and direct device GPS updates (no mobile data required).
- Touch map to replace the one selected pin.
- Coordinates are in Google Maps order: `latitude, longitude`; copy them with the button.

## Add the offline map data

Create `app/src/main/assets/maps/`, then copy this existing map database into it:

```powershell
New-Item -ItemType Directory -Force .\app\src\main\assets\maps
Copy-Item ..\data\philippines.mbtiles .\app\src\main\assets\maps\philippines.mbtiles
```

The app copies the bundled database to private app storage the first time it opens. The APK will be about 550 MB because it contains the full offline map.

## Build

1. Install a real JDK 17 and configure `JAVA_HOME` to it.
2. Open this folder in Android Studio.
3. Let Android Studio sync and download dependencies while connected to the internet. If it prompts for SDK packages, install API 36 and Build-Tools 36.
4. With the phone connected by USB debugging, select **Run**.

The first build needs internet for Gradle dependencies. Once installed, the map tiles and GNSS location run without cellular service or Wi-Fi. Offline road-by-road routing is not bundled because it needs a separate routing graph/engine.
