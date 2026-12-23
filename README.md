# Fleet Track

A small Android app that captures the phone's current location on demand and
shows it on an OpenStreetMap map with its latitude, longitude and fix time.

## Build and run

Open the project in Android Studio with JDK 17 and Android SDK 35 installed, or
run `./gradlew :app:assembleDebug`. Install the resulting
`app/build/outputs/apk/debug/app-debug.apk` on an Android 6.0 or newer device.

Enable the device's location services, press **Get current location**, and
grant location permission. Approximate location works too, but may be less
accurate. A location fix can take time, particularly indoors; try again if the
request times out. The displayed time is the time of the location fix. The app
does not track location in the background. Map tiles require internet access.

Map data © [OpenStreetMap contributors](https://www.openstreetmap.org/copyright).