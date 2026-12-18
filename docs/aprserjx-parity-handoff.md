# APRSERJ64 developer handoff: catch up with APRSERJX

Requested December 15, 2026. Bring applicable APRSERJX features and tester repairs
to Windows while preserving existing Windows features, portable profiles and native
integration. This file is an implementation brief, not a completed-work report.
No emails are requested.

## December 18: Greg's weather-symbol report — open Windows action

Greg Depew (KB3KBR) reported December 18 at 06:52 EST that the updated Windows
map now stays positioned correctly, but weather stations look like earthquake
symbols. His comparison screenshots show the new blue-circle zigzag versus
the recognizable WX lettering in APRSIS32. Keep the confirmed map-position fix.

Investigation found the same artwork in Windows and Linux:
`assets/aprs-symbols/primary/5f.svg` draws only a white waveform in a blue circle.
The reported appearance is reproducible from that asset; do not assume the
decoder is turning weather reports into earthquakes. APRS `/_` is a weather
station; the actual earthquake symbol is alternate-table `\Q`. Reference:
[APRS symbol tables](https://www.aprs.org/symbols-win.html).

Replace the primary weather artwork with clearly legible, font-independent
white **WX** lettering in the blue circle, matching the established weather
appearance. Coordinate with the APRSERJX fix and reuse its rendering regression.
Verify position/WX packet decoding retains table `/` and symbol `_`, check the
actual packaged SVG at normal and enlarged map sizes in Basic and Full maps,
and verify a genuine `\Q` earthquake still keeps its own symbol. Preserve
alternate/overlaid weather symbols and do not relabel every station carrying
weather data. Keep temperatures, labels, SSIDs and click targets intact.

This entry records the report and diagnosis; it does not claim a Windows repair
or release. No private screenshots or email bodies are committed. No email reply
is requested.

Linux reference fix is now pushed in
[APRSERJX 613a24a](https://github.com/kj4dxk/APRSERJX/commit/613a24ac75dc3ab018875d4f7f8274a49f00a13b).
Port its `assets/aprs-symbols/primary/5f.svg` and
`WeatherSymbolRenderingTest.kt`. The test fails on the old artwork and passes
with the replacement at 24/32/48 pixels; the complete Kubuntu suite passes 318
cases with five optional skips. Basic and Full map checks show WX, a numbered
weather overlay and the genuine earthquake symbol together. The Linux fix is
unreleased; .0750 downloads still contain the earlier artwork.

## Reference revisions and starting point

- Linux reference: [APRSERJX 2026.12.15.0750](https://github.com/kj4dxk/APRSERJX/releases/tag/2026.12.15.0750),
  commit `df9d26cf99522a88fb748dc703c88d1642511d92`. Source is also available in
  the sibling `../APRSERJX` checkout. Read its `RELEASE-NOTES.txt` and
  `docs/linux-tester-validation.md` for implementation and actual verification.
- Windows comparison: fetched `origin/main` at
  `366f0d10e43118791aff66d04ad7db945e918224`, version `2026.12.09.0814`.
  The local checkout was clean but five commits behind that branch when this
  brief was written. Inspect current work and synchronize safely before porting;
  do not overwrite another developer's changes or replace Main.kt wholesale.
- Both reference branches already pin APRSERJui
  `9006ddaee86c0c4b9d6275aeb2812cf0a2cc3d77` and APRS core
  `cd5f0c8c9db9dabe8ea3cea8bafc24b50cd38bd9`. The older local Windows checkout
  has an older core pin. Recheck upstream before final integration; do not
  describe an already-present upstream repair as missing.
- Windows already has docked tools, an information/update ribbon, updater
  confirmation/progress/cancellation, TOML startup recovery, unknown-key
  preservation, one status row per port, corrected archive readings, and a
  subsequent Full-map icon-stability repair. Retain and regression-test these.
  Generic settings interchange is not the newer legacy conversion feature.

All source names below refer to `src/main/kotlin/org/aprserj64/` in APRSERJX;
test names refer to its corresponding `src/test/kotlin/org/aprserj64/` directory.

## 1. Settings compatibility, map state and window placement

Port `SettingsCompatibility.kt` and its integration with `PortableSettings.kt`:
convert recognized older quoted numbers/booleans, serialized lists and BOM-marked
Unicode input. Validate the complete result before replacement, retain unknown
extensions and preserve an exact original backup. Invalid or ambiguous settings
must remain untouched, with Retry/recovery inside the app. Include the actual
December 5 .0742-generated TOML fixture; it is not Don's unavailable exact file.

Keep Windows settings beside its portable launcher. Add About's **Open settings
folder** and **Copy settings path** actions using the resolved profile, including
explicit overrides. Windows already displays the path; Linux's move from a
hidden profile to `~/APRSERJX` is a Linux-specific migration, not a Windows path.

Port `LastMapView.kt`, `MapHome.kt`, `WindowPlacement.kt` and their AppModel/Main
lifecycle integration. Persist the latest map center/zoom and normal window
position/size/maximized state to TOML on close; restore on open and update
restart. Preserve normal bounds while maximized/minimized. Clamp offscreen
bounds after monitor changes without discarding valid secondary-monitor or
negative desktop coordinates. Account for Windows DPI and window decorations.

Use the same portable keys, including `display.window_position_saved`,
`display.window_x/y/width/height/maximized`, `map.last_*` and `map.home_*`.
Keep **Home / Save home / Me** distinct: a saved preferred Home includes zoom;
the last viewport and configured/transmitted station position are independent.
Changing tile sources must preserve all three.

References: `SettingsCompatibilityTest`, `SettingsInterchangeTest`,
`LinuxMapStateTest`, `LinuxDecember15Test`, `LastMapView.kt`, `MapViews.kt`.

## 2. Apply, port removal and GPS safety

Port the draft/baseline merge repair in `PortWorkspaceDraft.kt`,
`PortWorkspace.kt`, `PreferencesDialog.kt` and `AppModel.kt`. Background window
or map-layout changes must not produce a false "another window" conflict.
Merge unrelated changes, reject a conflicting edit to the same field, and keep
the draft after failure. Remove ports by stable identity, not a changing row
index; renaming/removal must preserve or safely disable dependent routes.
Apply must work directly without visiting other tabs first.

GPS removal needs an in-window explanation/confirmation and Undo. Switching to
fixed position must pause beaconing rather than transmit an old or unconfirmed
fix. Retain deliberate Disconnect across restarts and prevent test logins from
enabling connections or beaconing. Compare the APRS-IS/FireNet feed repairs and
tests too; the built-in station connection must remain distinct from additional
receive-only feeds, with accurate per-source counters and subscriptions.

References: `PortWorkspaceDraftTest`, `LinuxTesterFollowupTest`,
`LinuxFeedRegressionTest`, `LinuxRemainingRegressionTest`,
`DecemberTesterRegressionTest` and `PortStatusPanel.kt`.

## 3. Create and move objects directly on the map

Port `MapObjectEditor.kt` and map/Preferences/BeaconConfiguration integration.
Provide **New object** and an empty-map context-menu action, map-point selection,
and dragging of an editable local object's symbol. Keep a visible preview and
**Save / Cancel** within the map's right panel. Save validates the draft and
checks for concurrent object changes; Cancel/Escape leaves saved coordinates,
routes and output state unchanged. Received remote stations are not editable
local objects.

New objects use `location_set=false`, show an unset location and start disabled.
An unset object cannot be enabled or transmitted. Do not seed a new object with
Florida, the station position or an apparently valid 0,0. Preserve an explicitly
chosen real 0,0 using the location-set flag. Inherited existing objects must
retain their intentional coordinates and enabled state during conversion.

When symbols overlap, offer all hit identities before the station action menu;
offset labels must still select the correct station. Preserve distinct SSIDs.
References: `LinuxDecember15Test`, `MapHitTest`, map overlay implementations.

## 4. Decoded station data and weather identity

Port `StationObservations.kt` and the selected-station details integration.
Show decoded weather and latest telemetry for the exact selected station/object
identity, including reports without positions. Include receive time, configured
units, channel names, equations, units and digital-bit sense; missing fields
remain unknown. Older samples cannot overwrite newer data, equal-time samples
prefer the last arrival, and selection changes reset the details scroll.
Global Weather Reports/Telemetry tools remain available.

Port the explicit station-versus-object weather mode and optional
`weatherstation.callsign` SSID under the same base call. Blank uses the normal
station identity. Station mode ignores a leftover object name; conversion
preserves an intentional old named object. Retain conventional timestamped WX,
unknown fields, the standard WX symbol table, and h00 = 100% humidity.
Clear the old local temperature label after identity changes and honor
`weather.label_age_minutes` for stale labels.

References: `LocalSensors.kt`, `AdvancedPreferences.kt`, `OperatingAutomation.kt`,
`StationLabels.kt`, `StationObservationsTest`, `DecemberTesterRegressionTest`,
`LinuxRemainingRegressionTest`, `LinuxDecember15Test`.

## 5. Compact ribbon, focus mode and map behavior

Match the current compact wrapping command row: avoid duplicate connection
text and duplicate Settings entry points, show unread counts on Messages, and
suppress the empty Show messages strip. Keep Packet monitor and Manage ports
reachable even with many configured ports. Retain configurable ribbon auto-hide.

Opening a tool, station detail, Stations or Messages from Focus must reveal the
requested panel. Escape closes the active panel/editor or restores Focus.
Ensure Sources and its editing flow use the bounded right-hand panel alongside
the other docked tools, retain their drafts, and keep Close/Save accessible in
small windows. Closing a tool restores the saved Messages-pane visibility.
Keep routine errors and update questions in the information ribbon below the
main controls. Preserve intentional independent tracking windows.

Use APRSERJui's shared palette and OS theme state so the System theme follows
Windows dark/light changes; retain explicit user theme overrides.

Right-click opens the station menu without recentering. Selection and inspection
must not silently move/zoom the map; Follow and Locate are explicit, and selecting
another station stops an existing Follow. Retain the latest Windows Full-map
symbol-stability fix while checking trails, packet paths and decoded labels.
Verify default/custom tile sources, credits, named-source selection and viewport
preservation. Linux Wayland snapshot work is a behavior reference; keep the
Windows renderer and do not copy Linux rendering workarounds indiscriminately.

References: `Main.kt`, `NavigationControls.kt`, `DesktopPanels.kt`,
`NamedMapSources.kt`, `LinuxUiRequestsTest`, `LinuxTesterFollowupTest`.

## 6. Managed KISS shutdown and diagnostics

Port managed TNC exit/reinitialization fixes in `DevicePort.kt`, `RadioPorts.kt`,
`PortPreferences.kt` and `LegacyPorts.kt`. Honor editable `kiss_exit_on_close`,
run configured close commands on close/Apply/termination, avoid duplicate KISS
exit commands, preserve imported binary commands, and recover once when a prior
version left a managed modem in KISS. Simply(KISS) remains unmanaged.

Retain per-port packet/LOG/raw RX diagnostics, including open/retry failures and
undecodable bytes. Compare burst/backpressure fixes before claiming every packet
reaches the station model. Hardware behavior remains unverified until tested on
the real device; use simulated transports for repeatable regression tests.
References: `DecemberTesterRegressionTest`, `PortDiagnosticsTest`,
`LinuxReceiveBurstTest`, `LinuxUiRequestsTest`.

## 7. Preserve and finish updater parity

Windows was the model for Linux .0750, so retain its existing shared ribbon and
native updater. Check through Help, About and Settings search reads metadata
only. Confirm **Install and restart / Cancel** before downloading; show progress,
verification, cancellation, failures and retry in-window. Save current layout
before handing off/restarting, retain the same profile/data, and provide a usable
recovery path after a verified download or restart failure. Linux has
**Restart now / Later** for an already-prepared update; implement equivalent
Windows recovery if absent. Never force an update after cancellation.

Use `LinuxUpdateWorkflowTest`/`LinuxUpdatesTest` as behavioral references for
bounded stalled reads, incomplete downloads, SHA-256 rejection and no activation
after cancellation. Keep Windows product-version checks and tests for paths with
spaces, missing Get-FileHash, a held executable and failed restart. Linux's
systemd handoff, DEB/RPM extraction and profile layout are not Windows code.

## Reuse and completion checks

Follow `docs/shared-desktop-ui.md` and APRSERJui's AGENTS.md. Shared presentation
and pure reusable desktop helpers belong in APRSERJui only when its boundaries
allow; APRS protocol logic belongs in core. Keep application models, filesystem,
updater execution, OS/device access and native map hosts in each app. Do not add
desktop dependencies to Android/iOS. Advance consumer pins only to tested commits.

Before calling Windows parity complete:

1. Create a per-item implemented/already-present/remaining checklist against the
   current Windows branch, citing code and tests rather than version numbers.
2. Port the relevant regression fixtures and run Windows core/UI/desktop tests.
3. Test the same TOML in X and 64 through repeated open/save cycles. Preserve
   extensions, ports, objects, routes, home/view/layout and explicit disconnect;
   report OS-specific paths/devices clearly without rewriting them silently.
4. On Windows, visibly test small/large windows, both themes and OS theme changes,
   multiple monitors/DPI, maximize/restore and close/reopen without border drift.
5. Visibly test object create/drag/Save/Cancel, overlap selection, WX SSIDs,
   positionless decoded data, direct Apply and GPS removal using safe test data.
6. Exercise actual in-app update confirmation, cancellation, checksum failure,
   retry and restart in an isolated portable folder whose path includes spaces.
   Confirm settings/data and map/window state survive and no error popup appears.
7. Build/package, document tested results and limitations, then follow the user's
   release instructions. Do not infer Windows success from Kubuntu's results.
   Linux .0750 passed 316 tests with five optional skips plus distribution install
   checks; those are Linux evidence, not Windows certification.

## Windows verification — 2026.12.15.0917

Compared Windows 896bf17 plus the December 15 changes with X df9d26c. Upstream
core cd5f0c8 and UI 9006dda still match the Windows pins.

| Area | Windows status | Evidence |
| --- | --- | --- |
| 1. Profile and layout | Existing TOML conversion and Home retained. Added About folder/path actions and saved window coordinates. | SettingsCompatibilityTest, SettingsInterchangeTest, LinuxMapStateTest, LinuxDecember15Test and repeated Windows demo launches with the same viewport and bounds. |
| 2. Ports and GPS | Existing draft merge, GPS removal and independent feeds retained. Fixed portable NMEA/GPSD representation for ports and presets. | PortWorkspaceDraftTest, LinuxTesterFollowupTest, LinuxRemainingRegressionTest and LinuxFeedRegressionTest. |
| 3. Map objects | Implemented MapObjectEditor, explicit unset state, preview, conflict checks and overlap chooser. | LinuxDecember15Test and MapHitTest. Verified disabled Save before placement, drag, Escape, save, reopen and the two-call chooser on Windows with local demo data. |
| 4. Observations | Retained exact-identity readings. Added WX label expiry and identity invalidation. | StationObservationsTest, DecemberTesterRegressionTest and LinuxDecember15Test. |
| 5. Desktop and maps | Retained dock, palette and Windows map host. Added source draft retention per window, legacy URL normalization at request time and station overlay recovery. | FullMapStationIconTest, LinuxMapStateTest and dark/light demo. With HTTP 503 from the default tile source, stations, labels and object preview remained visible. Selecting OpenStreetMap loaded streets at the same center. |
| 6. KISS | Existing managed close and prompt recovery retained. | DecemberTesterRegressionTest, PortDiagnosticsTest and LinuxReceiveBurstTest use simulated inputs. |
| 7. Updates | Added verified Restart now/Later choice and revalidation before replacement. Later keeps the prepared download for the current session. Check again to resume. Closing without activation discards it. | A loopback fixture substituted metadata and asset URLs in a temporary worker copy. Cancel fetched no executable, a bad digest failed, and a verified download waited for activation. portable/test-update.ps1 exercised successful startup and rollback under paths with spaces. A held target retained its original content. |

Remaining verification includes exchanging the same live profile with a running
Linux installation, physical radio tests, multi-monitor DPI and live OS theme
changes, and a full end-to-end update through the production ribbon. GPS removal,
direct Apply, positionless data and WX identity were exercised by regression
tests. The Linux-specific profile migration and installer remain in X.
