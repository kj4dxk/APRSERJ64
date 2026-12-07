# Shared desktop UI

APRSERJX and APRSERJ64 consume the same pinned APRSERJui module from
`shared/APRSERJui`. It owns the ribbon presentation, sidebar frame and scrollable
forms. Each application supplies content, actions and its current Material theme.
This keeps ribbon dimensions and desktop presentation changes together.

The APRS core remains independent of Compose and desktop UI. Android and iOS
continue using their own interfaces. Map rendering hosts, OS integration, device
access and updater execution stay in the appropriate application.

Sources is docked beside the Linux map and uses the same panel frame as Messages.
Station details, weather, telemetry, track history, map location search and the
packet monitor are candidates for subsequent panels. Keep deliberately independent
tracking maps available as separate windows. Wide settings/port editors need a
resizable workspace and draft-preserving navigation before they move into a dock.

A shared UI change must be checked in both desktop apps before advancing their
submodule pins. Keep application-specific models out of the UI module; add explicit
values, content slots and callbacks instead. Native runtime dependencies stay with
each executable. Clone application repositories with recursive submodules.
