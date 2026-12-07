# Querying the APRS-IS full-feed archive

Under Settings → Track logging, set **Record the full APRS-IS feed to SQLite** to **callsign default**, **on**, or **off**. The callsign default enables recording for KJ4DXK and its SSIDs and disables it for other stations. An explicit on or off choice applies across callsign changes. The recorder uses a separate receive-only connection to the configured full-feed endpoint. It retries after a disconnect. The map and radio ports keep their existing subscriptions. To run unattended, start the portable executable with `--full-feed-worker` in a scheduled task. This worker watches the same settings file and can run while the map is closed. The worker and map share a single recorder lock.

Open `aprs-is-feed.sqlite` beside the portable executable with any SQLite client. Use read-only mode for analysis and short-lived read transactions so SQLite can checkpoint the write-ahead log. With the SQLite command-line tool, use:

```console
sqlite3 -readonly aprs-is-feed.sqlite
```

Or run this Python example from the folder containing the archive:

```python
import sqlite3
from pathlib import Path

uri = Path("aprs-is-feed.sqlite").resolve().as_uri() + "?mode=ro"
with sqlite3.connect(uri, uri=True) as db:
    for row in db.execute("""
        SELECT id, datetime(received_ms / 1000, 'unixepoch'), source, hex(data_type), raw
        FROM packets ORDER BY id DESC LIMIT 10
    """):
        print(row)
```

* `frames` stores each complete input line, including duplicates, malformed packets and server comments. The integer primary key preserves arrival order. Each row has a connection ID, receiver timestamp in UTC milliseconds and the original bytes without the line terminator. The timestamp index supports time-range analysis.
* `sessions` stores the configured host, port, and start and end timestamps once per connection. An empty end timestamp means active or interrupted before a clean close.
* `packets` is a view of non-comment frames, with source callsign and the one-byte APRS data type extracted on demand. Use `raw` for the original header, path and payload. Timestamps represent reception at this computer.

There is no expiry policy. Recording pauses while the machine, storage or feed is unavailable. The feed provides no replay for those gaps. Use SQLite’s online backup API to copy a live archive.
