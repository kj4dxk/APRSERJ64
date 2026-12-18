# Shared desktop UI

APRSERJX and APRSERJ64 consume the same pinned APRSERJui module from
`shared/APRSERJui`. It owns ribbon presentation, sidebar frames and exclusive panel state, scrollable
forms, information/update ribbons, help/settings controls, choice menus and the
desktop palette. Each app supplies values, actions, theme choices and OS theme state.
This keeps ribbon dimensions and desktop presentation changes together.

The APRS core remains independent of Compose and desktop UI. Android and iOS
continue using their own interfaces. Map rendering hosts, OS integration, device
access and updater execution stay in the appropriate application.

Sources is docked beside the Linux map and uses the same panel frame as Messages.
Station details, weather, telemetry, track exports/history, map location search,
imported-point details and packet monitoring also occupy the right sidebar. Only
one auxiliary panel is open at a time. Closing it restores the saved Messages
visibility. The location-search draft survives panel switching. Keep deliberately independent
tracking maps available as separate windows. Wide settings/port editors need a
resizable workspace and draft-preserving navigation before they move into a dock.

A shared UI change must be checked in both desktop apps before advancing their
submodule pins. Keep application-specific models out of the UI module; add explicit
values, content slots and callbacks instead. Native runtime dependencies stay with
each executable. Clone application repositories with recursive submodules.

## Shared APRS artwork

The pinned core owns assets/aprs-symbols: canonical SVGs, native PNG derivatives
and an integrity manifest. The app consumes these resources directly; see
shared/aprs-core/SHARED-ARTWORK.md before changing artwork. Platform UI and
application branding stay in their host repositories.

The core also supplies the shared tocalls.json device catalog and aprs_servers.json
first-run server presets at their existing classpath paths. Saved server settings
and user-selected device catalogs continue to override these bundled defaults.
