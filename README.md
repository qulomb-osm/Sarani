<div align="center">

<img src="docs/images/streetmapper-banner.jpg" alt="StreetMapper — Offline Street-Level Imagery & JOSM Mapping" width="100%" />

# StreetMapper

**100% Offline Street-Level Imagery, GPS Survey Annotation & One-Tap JOSM Export for OpenStreetMap Field Mappers**

[![Platform](https://img.shields.io/badge/Android-7.0%2B%20(API%2024%2B)-3DDC84?style=for-the-badge&logo=android&logoColor=white)](#field-mapper-quick-start)
[![Offline](https://img.shields.io/badge/Network-100%25%20Offline%20(No%20Internet%20Permission)-00E5FF?style=for-the-badge&logo=airplane&logoColor=black)](#100-offline-privacy--permissions)
[![JOSM](https://img.shields.io/badge/Export-JOSM%20GPX%20%2B%20EXIF%20ZIP-FFB300?style=for-the-badge&logo=openstreetmap&logoColor=black)](#opening-your-survey-in-josm)
[![Mapsforge](https://img.shields.io/badge/Offline%20Maps-Mapsforge%20.map-4CAF50?style=for-the-badge)](#step-2--load-an-offline-mapsforge-map-file)
[![License: GPL v3](https://img.shields.io/badge/License-GPLv3-blue.svg?style=for-the-badge)](LICENSE)

<p>
  <a href="#why-streetmapper">Features</a> •
  <a href="#field-to-josm-workflow">Workflow</a> •
  <a href="#field-mapper-quick-start">Quick Start</a> •
  <a href="#opening-your-survey-in-josm">JOSM Import</a> •
  <a href="#motion-blur-prevention--camera-heading">Anti-Blur &amp; Compass</a> •
  <a href="#100-offline-privacy--permissions">Privacy</a> •
  <a href="#building-from-source">Build</a> •
  <a href="#license">License</a>
</p>

</div>

---

## Why StreetMapper?

**StreetMapper** is built from the ground up for OpenStreetMap contributors who survey roads, footpaths, bike lanes, and rural tracks where mobile data is unavailable, expensive, or unwanted. Mount your phone on a bicycle, car dashboard, or carry it on foot — StreetMapper automatically snaps crisp, stabilized, compass-oriented roadside photos at your chosen distance interval and packages everything into a ready-to-open **JOSM ZIP archive**.

| Capability | What It Does for Field Mappers |
| :--- | :--- |
| **True 100% Offline Operation** | Uses raw hardware `GPS_PROVIDER`, on-device Mapsforge `.map` vector maps, and local SQLite storage. **No `INTERNET` permission** and **no Cloud Auto-Backup** (`allowBackup="false"`). |
| **Anti-Motion-Blur Camera Engine** | Combines a speed-adaptive **Smart Hybrid Shutter** (`1/250s`–`1/1000s`), hardware **OIS + EIS**, optical infinity focus lock while moving, and a **gyroscope jolt filter + 2-frame sharpest pick**. |
| **Compass Heading & 60° FOV Map** | Records the rear camera's True North compass heading (even when mounted sideways) with automatic GPS bearing fallback. Displays directional arrows on every map point plus a translucent **60° viewing cone** on the selected point. |
| **Split-Screen Review & OSM Tagging** | Inspect high-resolution photos (pinch-to-zoom) side-by-side with your offline Mapsforge track. Tap numbered points to jump instantly and attach notes with 13 one-tap **OSM quick-tag presets**. |
| **One-Tap JOSM Bundle Export** | Generates a verified `<project>_josm.zip` containing GPX 1.1 `track.gpx` and EXIF-geotagged `IMG_XXXX.jpg` files — complete with coordinates, altitude, True North `GPSImgDirection`, timestamps, and notes. |

---

## Field-to-JOSM Workflow

```mermaid
flowchart LR
    A["Roadside Field Capture<br/>GPS Distance Trigger · CameraX<br/>Anti-Blur · Rear-Lens Compass"] --> B["On-Device Storage<br/>Room SQLite + Local JPEGs<br/>0 Bytes Mobile Data"]
    B --> C["Split-Screen Offline Review<br/>Mapsforge .map · Direction Arrows<br/>60° FOV Cone · OSM Quick Tags"]
    C --> D["Verified JOSM ZIP Export<br/>track.gpx + EXIF IMG_XXXX.jpg<br/>GPSImgDirection &lt;camera_direction&gt;"]
    D --> E["Desktop JOSM<br/>Load GPX + Geotagged Photos<br/>Edit OpenStreetMap"]
```

---

## Field Mapper Quick Start

### Step 1 — Install the APK

1. Download the latest signed APK from the **[GitHub Releases](../../releases/latest)** page.
2. Open the APK on your Android device (**Android 7.0 / API 24 or newer**).
3. Allow installation from your browser or file manager if prompted.

> [!NOTE]
> StreetMapper requires no account, no login, and no Google Play Services. It works cleanly on stock Android, GrapheneOS, LineageOS, and de-Googled devices.

---

### Step 2 — Load an Offline Mapsforge `.map` File

StreetMapper renders full offline vector street maps directly in the review screen using standard **Mapsforge `.map`** files (no tile servers or mobile data required):

1. Download a free regional `.map` file from:
   - **[OpenAndroMaps](https://www.openandromaps.org/en/downloads)** *(recommended for rich cycling, footpath, and POI detail)*
   - **[Mapsforge Official Downloads](https://download.mapsforge.org/maps/v5/)** *(lightweight country/state extracts)*
2. Copy the `.map` file to your phone's `Downloads` folder (unzip if the download is a `.zip`).
3. Open **StreetMapper → Capture Settings** (gear icon) or tap the **Load .map** button inside any project's Review screen, and pick your `.map` file.

> [!TIP]
> If you don't load a `.map` file right away, StreetMapper still renders your full GPS track, numbered points, directional arrows, and 60° camera FOV cone over a clean high-contrast coordinate grid.

---

### Step 3 — Configure Capture Settings

Open **Settings** from the Project Hub before heading out:

| Setting | Range / Options | Default | Best For |
| :--- | :--- | :--- | :--- |
| **Trigger Distance** | `3 m` – `30 m` | `7 m` | `5–7 m` for dense urban signs & shops; `10–20 m` for rural highways |
| **Photo Resolution** | `1280×720` (Compact)<br/>`1600×900` (Balanced)<br/>`1920×1080` (High Detail) | `1280×720` | `1280×720` for long multi-hour rides; `1920×1080` for small street-name signs |
| **JPEG Quality** | `50%` – `90%` | `65%` | Balances sharp text readability with compact ZIP export size |
| **Anti-Blur Motion Mode** | `On` / `Off` | `On` | Keep enabled whenever capturing from a bicycle, scooter, or car |

---

### Step 4 — Record a Survey on the Move

1. Tap **New Survey** on the Project Hub and give your survey a descriptive name (e.g., `Main_St_Northbound`).
2. Grant **Camera**, **Precise Location**, and **Notifications** permissions when prompted.
3. Wait a few seconds outdoors for the green **GPS Locked** telemetry pill.
4. Start moving — StreetMapper automatically triggers a photo every time you travel your configured distance:
   - **Auto-Pause While Stopped:** Automatically pauses distance captures below `0.5 m/s` (`~1.8 km/h`) so red lights and stops never fill your storage with duplicate photos.
   - **Manual Shutter:** Tap the shutter button anytime to capture a specific landmark, house number, or sign on demand.
   - **OLED Stealth / Blackout Mode:** Tap the **Stealth (moon)** icon to black out the viewfinder and dim the screen while the foreground service keeps recording GPS + photos continuously — dramatically extending battery life on long surveys.
   - **Resume Anytime:** Stop a survey and return to the same project later to continue adding points seamlessly.

---

### Step 5 — Review, Inspect Camera Direction & Tag for OSM

Tap any project from the Hub to open the **Split-Screen Review** workspace (top/bottom on phones, side-by-side on tablets and landscape screens):

- **Interactive Offline Map (Lower/Right Pane):**
  - Displays your complete GPS polyline and every captured numbered waypoint.
  - **Camera Direction Arrows:** Every numbered point displays a crisp directional arrow showing which way the rear camera was facing when that photo was taken.
  - **60° Camera FOV Cone:** Tapping a numbered point highlights it with an amber reticle, a translucent **60° field-of-view viewing cone**, and a bold True North heading arrow — making it effortless to tell which side of the road a storefront, bus stop, or speed sign belongs to.
- **Photo & Annotation Pane (Upper/Left Pane):**
  - Pinch-to-zoom and pan to read distant street signs and opening hours; double-tap to reset zoom.
  - Read live point telemetry directly on the image overlay: GPS coordinates, speed (`km/h`), timestamp, and **camera heading badge** (e.g., `CAM 142° SE`).
  - Step point-by-point (`Prev` / `Next`) or tap any numbered pin on the map.
  - Tap **OSM Quick-Tag Chips** to append standard OSM tags in one tap:
    `maxspeed=50` · `maxspeed=30` · `highway=bus_stop` · `highway=crossing` · `highway=stop` · `surface=asphalt` · `surface=unpaved` · `smoothness=bad` · `oneway=yes` · `amenity=parking` · `shop=convenience` · `lit=yes` · `fixme=verify` — or type any free-form survey note. Notes are immediately written to the database and synced into the photo's EXIF `ImageDescription`.

---

## Opening Your Survey in JOSM

Tap **Export JOSM ZIP** from either the Project Hub or the Review screen and choose where to save `<project_name>_josm.zip` (internal storage, SD card, USB OTG, or local transfer).

### What's Inside the Exported Archive

```text
Main_St_Northbound_josm.zip
├── track.gpx        # GPX 1.1 track (<trk>) + linked photo waypoints (<wpt>) + <camera_direction>
├── IMG_0001.jpg     # EXIF-geotagged JPEG (Lat, Lon, Alt, True North GPSImgDirection, Note)
├── IMG_0002.jpg
└── ...
```

### 3-Step Desktop JOSM Import

1. **Unzip** `<project_name>_josm.zip` into a folder on your computer.
2. **Open `track.gpx` in JOSM** (`File → Open…` or drag-and-drop `track.gpx` onto the JOSM map viewport).
3. **Load the geotagged photos** by dragging all `IMG_*.jpg` files onto JOSM (or `File → Open…` selecting the JPEGs).

> [!TIP]
> Because every photo contains standard EXIF `GPSImgDirection` (referenced to **True North**, `"T"`), JOSM automatically draws camera viewing direction cones on the map layer — matching the exact arrows you saw in StreetMapper's review screen!

### Embedded Metadata Reference

<details>
<summary><strong>Click to inspect the exact EXIF &amp; GPX 1.1 schema written by StreetMapper</strong></summary>

#### JPEG EXIF Tags (`ExifInterface`)
| EXIF Tag | Value Written |
| :--- | :--- |
| `GPSLatitude` / `GPSLatitudeRef` | DMS rational + `N`/`S` |
| `GPSLongitude` / `GPSLongitudeRef` | DMS rational + `E`/`W` |
| `GPSAltitude` / `GPSAltitudeRef` | Meters above/below sea level (`0` / `1`) |
| `GPSImgDirection` / `GPSImgDirectionRef` | True North camera facing heading (`0.00°–359.99°`), ref `"T"` |
| `DateTimeOriginal` / `GPSDateStamp` / `GPSTimeStamp` | Local capture timestamp + UTC GPS date/time |
| `ImageDescription` | Your OSM tags / field annotation note |

#### GPX 1.1 Waypoint Example (`track.gpx`)
```xml
<wpt lat="47.3769000" lon="8.5417000">
  <ele>408.50</ele>
  <time>2026-11-30T14:22:10Z</time>
  <name>Point 1</name>
  <cmt>maxspeed=50; highway=crossing</cmt>
  <desc>maxspeed=50; highway=crossing</desc>
  <link href="IMG_0001.jpg">
    <text>IMG_0001.jpg</text>
    <type>image/jpeg</type>
  </link>
  <extensions>
    <camera_direction>215.4</camera_direction>
  </extensions>
</wpt>
```

</details>

---

## Motion-Blur Prevention & Camera Heading

Capturing sharp street signs from a moving bicycle or vehicle is notoriously hard with standard camera apps. StreetMapper uses a 4-layer hardware + software pipeline:

1. **Smart Hybrid Shutter (Speed-Adaptive Exposure):**
   | Travel Speed | Daylight Shutter Ceiling | Low-Light / Shade Behavior |
   | :--- | :--- | :--- |
   | `≤ 15 km/h` (walking / slow bike) | `1/250 s` | Smooth hysteresis fallback to Auto-AE when required ISO exceeds clean daylight range (`1000–1400 ISO`), keeping shaded streets bright and legible |
   | `15 – 40 km/h` (city cycling / urban driving) | `1/500 s` | Automatic Auto-AE fallback |
   | `> 40 km/h` (arterial / rural road) | `1/1000 s` | Automatic Auto-AE fallback |
2. **Hardware OIS + EIS & Optical Infinity Focus Lock:**
   - Enables optical (`OIS`) and electronic (`EIS`) stabilization whenever supported by the camera hardware.
   - Automatically locks focus to calibrated hyperfocal distance / optical infinity while moving (`≥ 0.5 m/s`) so autofocus never hunts on passing poles, windshield reflections, or tree branches.
3. **Gyroscope Jolt Filter + 2-Frame Sharpest Pick:**
   - Continuously monitors angular velocity from the gyroscope to detect potholes and handlebar bumps, briefly deferring capture until vibration settles (up to a tight deadline so points are never skipped).
   - Evaluates frame edge sharpness in real time and retains the sharpest captured frame.
4. **True North Rear-Camera Compass with Smart Fallback:**
   - Computes compass azimuth directly from the rear lens's optical axis (`-Z`) using `TYPE_ROTATION_VECTOR` (falling back to `ACCELEROMETER` + `MAGNETIC_FIELD`), corrected to **True North** offline via Android's built-in `GeomagneticField` model. Works accurately in portrait, landscape, or sideways handlebar/window mounts.
   - Automatically falls back to GPS travel bearing (or adjacent track-segment bearing for legacy surveys) if compass sensors are unavailable or the phone is pointed straight down.

---

## 100% Offline Privacy & Permissions

> [!IMPORTANT]
> **Zero Mobile Data Guarantee:** StreetMapper does **not** declare `android.permission.INTERNET` or `ACCESS_NETWORK_STATE` in its manifest, does **not** bundle any analytics/telemetry SDKs, does **not** call Google Play Services Location, and explicitly sets `android:allowBackup="false"` with empty cloud backup rules so your survey photos and GPS tracks never leave your device unless you manually export a ZIP.

| Android Permission | Why It Is Needed | Used for Network? |
| :--- | :--- | :---: |
| `CAMERA` | Captures street-level JPEG frames via CameraX | No |
| `ACCESS_FINE_LOCATION` / `ACCESS_COARSE_LOCATION` | Reads raw satellite coordinates, speed, altitude, and bearing from `GPS_PROVIDER` | No |
| `FOREGROUND_SERVICE` (`location` \| `camera`) | Keeps GPS distance tracking and camera capture alive during OLED Stealth mode or screen-off rides | No |
| `POST_NOTIFICATIONS` | Displays the ongoing capture status notification (Android 13+) | No |
| `WAKE_LOCK` | Prevents CPU sleep from dropping GPS distance triggers mid-survey | No |

---

## Field Tips & Troubleshooting

<details>
<summary><strong>GPS takes a moment to lock on first launch</strong></summary>

Because StreetMapper uses pure offline satellite `GPS_PROVIDER` (no cellular/Wi-Fi network assist), a cold start indoors or in dense urban canyons can take 20–60 seconds. Start the survey outdoors with a clear view of the sky before riding off.
</details>

<details>
<summary><strong>Preventing Android battery killers from stopping long rides</strong></summary>

On devices with aggressive background battery managers (Samsung, Xiaomi, OnePlus, Huawei), set StreetMapper's battery usage to **Unrestricted** in Android App Info so the foreground capture service runs uninterrupted for multi-hour surveys.
</details>

<details>
<summary><strong>Compass heading looks slightly off near metal bike frames or car dashboards</strong></summary>

Magnetometers can be deflected by strong magnets (such as magnetic phone mounts or car speakers). Use a non-magnetic mechanical clamp mount and perform a quick figure-8 phone wave before starting a survey to calibrate the device compass.
</details>

<details>
<summary><strong>My offline .map file loads but shows a blank background</strong></summary>

Make sure the `.map` file covers the geographic region of your captured GPS track and is a standard **Mapsforge v3/v4/v5** vector map (`.map`), not a raster `.mbtiles` file.
</details>

---

## Building from Source

StreetMapper is a standard Kotlin + Jetpack Compose Android project with no API keys or backend setup required.

### Prerequisites
- **JDK 11+**
- **Android SDK 36** (minSdk `24`, targetSdk `36`)
- **Gradle** / Android Studio

### Build & Run Unit Tests

```bash
# Clone the repository
git clone https://github.com/<your-username>/streetmapper.git
cd streetmapper

# Assemble debug APK
gradle :app:assembleDebug

# Run pure-JVM unit test suite (JOSM GPX/ZIP, camera heading math,
# hybrid shutter stabilization, and Mapsforge viewport tile planner)
gradle :app:testDebugUnitTest
```

### Tech Stack

| Layer | Technology |
| :--- | :--- |
| **Language & UI** | Kotlin, Jetpack Compose, Material Design 3 |
| **Camera & Stabilization** | AndroidX CameraX (`camera2`, `lifecycle`, `view`) + custom `HybridShutterPolicy`, `MotionStabilityMonitor`, `FrameSharpnessEvaluator`, `CameraCompassMonitor` |
| **Offline Vector Maps** | Mapsforge `0.25.0` (`mapsforge-map-android`, `mapsforge-themes`, `androidsvg`) with multi-worker atomic viewport tile caching |
| **Persistence** | AndroidX Room `2.7.0` (SQLite with non-destructive migrations) + Preferences DataStore `1.1.7` |
| **Image & Metadata** | Coil Compose `2.7.0`, AndroidX ExifInterface `1.3.7`, standard `ZipOutputStream` |

---

## Contributing

Contributions, bug reports, device compatibility notes, and field-mapping feature ideas are very welcome!

1. Fork the repository and create a feature branch (`git checkout -b feat/your-improvement`).
2. Keep StreetMapper **100% offline** — please do not introduce `INTERNET` permissions, cloud telemetry, or closed-source dependencies.
3. Add or update unit tests for core logic and verify `gradle :app:testDebugUnitTest` passes.
4. Open a Pull Request describing the field-mapping problem solved.

---

## License

StreetMapper is free and open-source software licensed under the **GNU General Public License v3.0 (GPL-3.0)**.
See the [LICENSE](LICENSE) file for the full license text.
