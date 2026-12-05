# Moving settings between Windows and Linux

APRSERJ64 and APRSERJX use the same desktop `settings.toml` schema and serializer.
Close the application before replacing its settings file, and keep a backup.
The existing settings-folder location is shown in Settings and startup recovery.

Copy the complete file, including named ports, objects, presets and server lists.
Coordinates, units, theme, map sources, routing rules and station-clear time retain
their values. Fields unknown to this version are retained when saving, including
extension tables and extra fields on named entries. Deleting a known port, object,
preset or server does not restore it from the original file.

Official updater and project-help links from the sibling application switch to
the running application's bundled defaults. Custom service addresses are retained.
The installed executable determines which release package is appropriate.

Hardware and filesystem names remain literal: Windows `COM3` and Linux
`/dev/ttyUSB0` describe different local devices. Select the correct local device
and adjust absolute file paths after moving a configuration. Relative paths must
have their referenced files copied with them. This does not automatically migrate
history databases, offline maps or imported files. Review enabled ports before
connecting hardware on a new machine.

Use a version containing this compatibility change on both systems; older builds
can discard fields that they do not recognize. Saving regenerates TOML formatting
and comments. Invalid syntax or invalid known-field values still require correction
in the existing in-window recovery flow; no file is silently reset.
