Windows tester repairs:

- Keep Basic map tiles inside the map area while zooming and panning.
- Render Full map through a compatible image path by default; retain wheel zoom, station selection, callsign labels and context menus.
- Add mouse-wheel zoom to Basic map. The View → Show callsigns option controls labels on both maps.
- Show port opening, retries and errors in Packet Monitor connection logs, even before a packet arrives.
- Rate-limit repeated map errors; suppress verbose idle messages during ordinary use. Upstream tile-service failures can still occur.
- Preserve reply-ACK message suffixes in acknowledgements, avoiding APRSIS32's Bogus (non)ReplyAck warning.

Use Help → Update from GitHub to install this release, verify the download and restart with your existing settings.
