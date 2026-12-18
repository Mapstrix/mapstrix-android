# Mapstrix Android SDK

<p align="center"><img src="docs/navigation.gif" width="230" alt="Simulated drive in central London on Android: search, route choice, then turn-by-turn navigation"><br><sub>Simulated drive, sped up. Map data © OpenStreetMap contributors.</sub></p>

Our own Kotlin code, with public APIs shaped like Mapbox's Android SDKs so apps can migrate with
import and name changes. Rendering uses unmodified upstream MapLibre Native (`org.maplibre.gl:android-sdk`).

| Module | Kind | What | Mapbox counterpart |
|---|---|---|---|
| `mapstrix-common` | JVM | `Mapstrix.configure`, `MapstrixOptions`, `Point`/`LineString`, `PolylineUtils`, `TurfMeasurement`/`TurfMisc`, `Location` | `MapboxOptions`, `mapbox-java` geojson/turf |
| `mapstrix-directions` | JVM | Directions v5 models, `RouteOptions`, `MapstrixDirections` client | `com.mapbox.api.directions.v5` |
| `mapstrix-navigation-core` | JVM | `RouteTracker` (snapping, progress, off-route, banners, voice, arrival), `RouteOptionsUpdater` (reroute), `RouteSimulator` | Nav SDK v3 `RouteProgress`, `RouteOptionsUpdater`, replay |
| `mapstrix-maps` | Android | `MapView`, `MapstrixMap`, `CameraOptions`, `Style`, `mapView.camera`, `mapView.location` | Maps SDK v11 |
| `mapstrix-navigation` | Android | `MapstrixNavigation` (routes, trip session, replay, observers, auto-reroute), `VoiceInstructionsPlayer`, `RouteLineView`, `NavigationCamera`, `ManeuverIconView`, drop-in `NavigationView` | Nav SDK v3 `MapboxNavigation`, observers, voice/route line/camera APIs, Drop-in UI |
| `sample` | app | `MainActivity` map, `NavigationActivity` simulated London drive, `ManeuverGalleryActivity` icons; token from `local.properties` | — |

Status: every module builds and has been run on the Pixel 9 emulator (Android 17): map styles, and simulated
turn-by-turn across London (banner, UK distances, ETA, vanishing route line, heading-up camera, roundabout icons).
25 unit tests. Not yet: lane guidance, Maven Central publishing, field tests on a real device with GPS.

Background guidance: `startTripSession()` and `startReplayTripSession()` start a location foreground service
(`withForegroundService = true` by default, as in Mapbox's SDK) whose ongoing notification shows the next
instruction and ETA; tapping it opens the app's launcher activity. The library manifest adds the location,
`FOREGROUND_SERVICE_LOCATION` and `POST_NOTIFICATIONS` permissions. Apps ask for notification permission at runtime
on Android 13+ (without it guidance still runs, the notification is just hidden) and, on Google Play, fill in the
foreground service declaration (type: location, navigation) in Play Console. Start the session while the app is in
the foreground; Android 12+ won't start the service from the background.

```bash
adb shell am start -n com.mapstrix.sample/.NavigationActivity            # simulated drive
adb shell am start -n com.mapstrix.sample/.NavigationActivity --ez gps true   # real GPS
```

## Build

```bash
export JAVA_HOME="/Applications/Android Studio.app/Contents/jbr/Contents/Home"   # any JDK 17+
./gradlew test                    # JVM unit tests
./gradlew :sample:assembleDebug   # needs sdk.dir in local.properties
```

`local.properties` (git-ignored):

```
sdk.dir=/Users/you/Library/Android/sdk
mapstrix.token=pk.…
mapstrix.baseUrl=https://api.mapstrix.com
```

Test fixtures in `mapstrix-directions/src/test/resources/fixtures/` are real Mapstrix API responses (London, OSM data).
