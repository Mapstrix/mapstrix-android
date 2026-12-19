<p align="center"><a href="https://mapstrix.com"><img src="docs/banner.png" alt="Mapstrix Android SDK" width="100%"></a></p>

[![License](https://img.shields.io/badge/license-Apache--2.0-4b2fd0)](LICENSE)
[![Android](https://img.shields.io/badge/Android-7.0+-4b2fd0)](https://mapstrix.com/docs/android)
[![Kotlin](https://img.shields.io/badge/Kotlin-2.1+-4b2fd0)](https://mapstrix.com/docs/android)

The Mapstrix Android SDK adds maps, directions and voice-guided turn-by-turn navigation to Android apps in the United
Kingdom. It is written in Kotlin, and its public API follows the shape of the Mapbox Android SDKs, so moving an existing app
is mostly a change of imports and names.

**[Documentation](https://mapstrix.com/docs/android)** · **[Quickstart](https://mapstrix.com/docs/quickstart)** · **[Get a free token](https://mapstrix.com/portal/login)** · **[Pricing](https://mapstrix.com/pricing)**

<p align="center"><img src="docs/navigation.gif" width="230" alt="Simulated drive in central London on Android: search, route choice, then turn-by-turn navigation"><br><sub>Simulated drive, sped up. Map data © OpenStreetMap contributors.</sub></p>

## Features

- A ready-made `NavigationView`, or separate parts to build your own screen
- Banners, voice, a route line that shortens as you drive, and a camera that follows you
- Automatic rerouting, and guidance that continues in the background
- Up to 100 points per route
- Light and dark vector maps, with map areas that can be saved offline
- Simulated drives for testing at your desk

## Install

A Maven Central release is coming. Until then, build the SDK into your local Maven repository (needs JDK 17 or later and the
Android SDK):

```bash
git clone https://github.com/Mapstrix/mapstrix-android
cd mapstrix-android
./gradlew publishToMavenLocal
```

Add `mavenLocal()` next to `google()` and `mavenCentral()` in `settings.gradle.kts`, then add the library:

```kotlin
dependencies {
    implementation("com.mapstrix:mapstrix-navigation:0.1.0")
}
```

## Use

Set your token once when the app starts:

```kotlin
Mapstrix.configure("pk.YOUR_TOKEN")
```

Add the view and start navigating:

```xml
<com.mapstrix.navigation.ui.NavigationView
    android:id="@+id/navigationView"
    android:layout_width="match_parent"
    android:layout_height="match_parent" />
```

```kotlin
val navigationView = findViewById<NavigationView>(R.id.navigationView)
navigationView.distanceUnit = DistanceFormatter.IMPERIAL
navigationView.simulateRoute = false
navigationView.listener = object : NavigationViewListener {
    override fun onArrive(waypointIndex: Int, point: Point, name: String?, isFinalDestination: Boolean) {
        if (isFinalDestination) finish()
    }
    override fun onCancelNavigation() = finish()
    override fun onError(message: String) {
        Toast.makeText(this@NavigationActivity, message, Toast.LENGTH_LONG).show()
    }
}

navigationView.startNavigation(
    origin = Point.fromLngLat(-0.1280, 51.5079),
    destination = NavigationWaypoint(Point.fromLngLat(-0.1132, 51.5031), name = "Waterloo"),
    waypoints = listOf(
        NavigationWaypoint(Point.fromLngLat(-0.1218, 51.5007), name = "Westminster Bridge", separatesLegs = false),
    ),
)
```

To build your own screen with `MapstrixNavigation` and its observers, see the
[navigation guide](https://mapstrix.com/docs/android/navigation).

## Background guidance

`startTripSession()` and `startReplayTripSession()` start a location foreground service
(`withForegroundService = true` by default, as in Mapbox's SDK) whose ongoing notification shows the next
instruction and ETA; tapping it opens the app's launcher activity. The library manifest adds the location,
`FOREGROUND_SERVICE_LOCATION` and `POST_NOTIFICATIONS` permissions. Apps ask for notification permission at runtime
on Android 13+ (without it guidance still runs, the notification is just hidden) and, on Google Play, fill in the
foreground service declaration (type: location, navigation) in Play Console. Start the session while the app is in
the foreground; Android 12+ won't start the service from the background.

## Modules

| Module | What it contains | Mapbox counterpart |
|---|---|---|
| `mapstrix-navigation` | `NavigationView`, `MapstrixNavigation`, observers, voice, route line, camera, turn icons | Navigation SDK v3, Drop-in UI |
| `mapstrix-maps` | `MapView`, `MapstrixMap`, `CameraOptions`, `Style`, location and gestures | Maps SDK v11 |
| `mapstrix-navigation-core` | Route tracking, progress, off-route detection, rerouting and simulation (no Android dependency) | `RouteProgress`, `RouteOptionsUpdater`, replay |
| `mapstrix-directions` | Directions v5 client and models (no Android dependency) | `com.mapbox.api.directions.v5` |
| `mapstrix-common` | Token and settings, geometry, distances (no Android dependency) | `MapboxOptions`, mapbox-java |
| `sample` | Map, simulated London drive and turn icon screens | |

`mapstrix-navigation` brings in the others. Moving from Mapbox? See the
[Android migration guide](https://mapstrix.com/docs/migration/android).

## Good to know

- **Coverage:** the United Kingdom only. Requests elsewhere return no route.
- **No live traffic:** routes use typical road speeds.
- **Attribution:** every map must show "© OpenStreetMap contributors". The SDK does this for you.
- **Not yet:** lane guidance, Android Auto and Maven Central.

## Help and contributing

Found a bug or missing something? [Open an issue](../../issues/new/choose). For account questions, email
[support@mapstrix.com](mailto:support@mapstrix.com). Please report security problems
[privately](https://github.com/Mapstrix/.github/blob/main/SECURITY.md). Before you send a pull request, read the
[contributing guide](https://github.com/Mapstrix/.github/blob/main/CONTRIBUTING.md).

## Licence

[Apache-2.0](LICENSE). Maps are drawn by [MapLibre Native](https://github.com/maplibre/maplibre-native), used unmodified.
Mapbox is a trademark of Mapbox, Inc. Mapstrix is not affiliated with Mapbox.

## Build the SDK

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

Run the sample drive on a device or emulator:

```bash
adb shell am start -n com.mapstrix.sample/.NavigationActivity                 # simulated
adb shell am start -n com.mapstrix.sample/.NavigationActivity --ez gps true   # real GPS
```
