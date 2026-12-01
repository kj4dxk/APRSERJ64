# APRSERJX Linux desktop feasibility and shared-core review

Reviewed November 30, 2026 against the APRSERJ64 Windows checkout, the local Android client, and [jpwatters/APRSERJi](https://github.com/jpwatters/APRSERJi) at 70a15f3. APRSERJ64 is the maintained desktop source. The sibling aprsis64 directory is an audit workspace.

## Desktop UI and map

Start the Linux prototype from APRSERJ64 with Compose Desktop and MapLibre Compose. This preserves the ribbon, port editor, station selection, tracking windows, local raster server and offline-area chooser. The Windows build already uses Compose Desktop 1.12.1 and MapLibre Compose 0.20.0. The build currently selects a Windows x64 Vulkan runtime explicitly.

For the first prototype, select the Linux x64 Vulkan runtime at build time and package on Linux. Maven Central also has 0.20.0 Linux x64 OpenGL and Linux ARM64 Vulkan/OpenGL artifacts. Test each backend with its matching host renderer and driver. Availability in Maven establishes packaging feasibility only. OpenGL interop requires external-memory support. Measure actual rendering before selecting defaults or offering a fallback. Keep ARM64 as a separate validation target.

Qt Quick with the MapLibre Qt Location plugin is a viable native alternative if the Compose renderer cannot meet hardware requirements. It would require a QML UI, a new bridge to the Kotlin domain model and independent tests for window focus, map selection and keyboard navigation. A working Compose prototype would avoid that work.

- [MapLibre Compose platform and driver requirements](https://maplibre.org/maplibre-compose/getting-started/)
- [Pinned Linux x64 Vulkan artifact](https://repo.maven.apache.org/maven2/org/maplibre/compose/maplibre-compose-runtime-vulkan-linux-x64/0.20.0/)
- [Pinned Linux ARM64 OpenGL artifact](https://repo.maven.apache.org/maven2/org/maplibre/compose/maplibre-compose-runtime-opengl-linux-arm64/0.20.0/)
- [Compose Desktop Linux deb and rpm packaging](https://kotlinlang.org/docs/multiplatform/compose-native-distribution.html)
- [MapLibre Qt Location plugin](https://maplibre.org/maplibre-native-qt/docs/group__QMapLibreLocation.html)

## What the clients can reuse

| Responsibility | Owner and evidence |
| --- | --- |
| APRS protocol, messages, filters, radio framing and routing | Core commonMain contains AprsProtocol, AprsMessages, AprsFilters, PacketFilter, Ax25Ui/KissDecoder, AprsTnc and RadioRouting. Both JVM clients consume the core Gradle project. Apple builds commonMain and appleMain into its AprsCore XCFramework. |
| Beacon eligibility, reconnect, GPS and GPX | BeaconEngine, NmeaPosition, GpsDiagnostics and MobileRadio in commonMain. Android MobileAprs already calls shared retry and GPX functions. Retain OS location acquisition and durable file writes in clients. |
| Weather | WxNow.decode takes the observation, clock, age limit and time-zone ID. WxNow.weatherFields encodes SI observations as APRS fields. Windows calls both. The Apple fork also handles Tempest, luminosity and pressure correction. Its LocalWeather uses m/s while AprsWeather uses km/h. Preserve these fields and convert units when adapting its WeatherInput; feeding the same numeric value into both models would corrupt wind reports. |
| Offline maps | OfflineTiles in commonMain contains XYZ bounds, date-line handling, circular and rectangular coverage and spiral enumeration. Reuse that geometry for Linux. The Apple fork's TileCache.tiles(in:zoom:) is another consumer candidate. Keep its per-provider download permissions, MapKit coordinate adapter, file storage and URLSession in Apple. Windows retains quotas, network scheduling, cache, estimate UI and rendering. |
| Desktop coordination | Share Compose ribbon, dialogs, map layers and view models between Windows and Linux via the same desktop sources. ViewportFilters currently combines map viewport ownership with APRS filter composition. Keep window identity in desktop code. If mobile clients adopt multi-viewport filtering, lift the area-union and filter-length rules with cross-client fixtures. |
| Platform adapters | WindowsBleKiss and the updater launch Windows-specific helpers. Linux needs BlueZ integration for BLE, device permissions for USB/SPP, package-appropriate updates and Linux data directories. Preserve the independent per-port state machine. Reuse TCP, KISS, AGW and TNC2 logic. Apple keeps its SwiftUI/MapKit UI and OS device access. |

Android and the Apple fork pin an earlier submodule revision. An isolated APRSERJa checkout built its debug APK against b3c14f4 with its Kotlin 2.2.21 toolchain. Consumers must update their pin to adopt the new API. Keep the app's APRS-IS and RF transmit permissions explicit on every platform. Compile Apple targets on macOS because the Linux and Windows builds do not verify the XCFramework or Swift export.

## First native Linux acceptance run

Build a deb or rpm on Linux with the selected JVM and native renderer. On X11 and Wayland test an online tile, a downloaded tile with Internet disconnected, a visible station and callsign, and a second tracking window on a scaled monitor. Switch focus and confirm both maps repaint without changing the selected station. Record GPU, driver, backend, session type, distribution and scale when recording results.

Test per-user writable config, SQLite, GPX and cache locations with a read-only install directory. Check the TCP modem with Dire Wolf, then USB serial and BlueZ on hardware. Keep updates and the Windows BLE helper out of the Linux startup path. An installed package should work without a Windows compatibility layer.
