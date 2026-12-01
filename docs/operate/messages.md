# Messages and conversations

**Messages → Join HOTG**, beside **Send email**, opens the APRS Thursday chat window and queues a quiet join to ANSRVR over APRS-IS. Use **Send to group** when you want to post. **Member count**, **Group details**, and **Keep alive** apply to the selected group. **Group directory** requests descriptions for all groups. These controls are also available from **ANSRVR commands** in a direct conversation with ANSRVR.

## Start a conversation

1. Select a station on the map or in the station list. The right panel opens that callsign's conversation.
2. To address a station not shown on the map, use **Chats**, enter **Callsign-SSID**, and select **Chat**.
3. Check the identity shown after **As**.
4. Leave **Delivery: Automatic** for normal use. Open it to choose Radio only / Internet only or change acknowledgment requests.
5. Enter your message and select **Send**, or press **Enter** or **Ctrl+Enter**.

Chats and their outgoing queue are stored in `data/chats.sqlite` and survive restarts. Conversations are scoped to the local account; switching your callsign does not merge histories from different identities.

Unsent drafts stay with each callsign while switching conversations during the current session. Drafts are not saved across app restarts. Sent/received messages and the outgoing queue are saved.

You can send another message while earlier messages are queued, waiting for acknowledgment or finished. Each message has its own delivery state and retry history. New messages take priority over eligible retries; normal transmission pacing still applies.

## Understand routes

| Route | What APRSERJ64 does |
| --- | --- |
| Automatic (stored as `best`) | Prefer a recently learned local-client route, then a suitable heard RF route; otherwise verified APRS-IS or an eligible RF fallback |
| Radio only (`rf`) | Use an eligible radio output rather than APRS-IS |
| Internet only (`is`) | Use the upstream verified APRS-IS connection |

A recently learned local client that disappears causes a local-send failure rather than silently redirecting that conversation. Per-conversation choices are saved. For a radio route, the relevant port must allow transmission and messages.

## Delivery states

The chat shows plain-language status on its own line, with the timestamp and delivery-attempt count below it. **Sent — waiting for acknowledgment** means the local send succeeded but remote receipt is not yet confirmed. **Delivered — acknowledgment received** confirms an acknowledgment came back. The stored state names below remain useful for diagnostics.

| State | Meaning and next action |
| --- | --- |
| QUEUED | Waiting for an eligible send attempt; check the route and connection |
| SENDING | An attempt is in progress |
| WAITING | Sent locally and waiting for ACK |
| ACKNOWLEDGED | Acknowledgment received for the message ID |
| SENT | No ACK was requested and the local send succeeded; remote receipt is unconfirmed |
| NO_ACK | Retry/age limit reached without acknowledgment |
| REJECTED | Remote rejection received |

Version 0.8.0 allows up to five attempts, with a 30-second eligibility interval and a 15-minute queue age limit. It does **not** reproduce APRSIS32's historical seven-retry/second-retry schedule. **Retry as new message** creates a new outgoing message for an exhausted/rejected entry. A received `?APRSM` requeues pending/unacknowledged messages for that requester, retaining their original IDs and history timestamps; it does not reopen acknowledged or rejected entries.

## Message length and special characters

An APRS message body is limited to 67 bytes. APRSERJ64 accepts up to 300 characters and splits long text into numbered messages. Each part is delivered independently. Use printable ASCII or Greek text. Greek uses UTF-8, as in APRSIS32, so fewer Greek letters fit in each packet; `{`, `|` and `~` are reserved by the composer/packet format. A multipart exchange can arrive incompletely or out of order.

## Chats and history

Long messages from APRSERJ64 appear as one card. Expand **Show packets** to inspect the IDs, timestamps and acknowledgments. The client associates inbound parts when the numbered body and the multipart packet IDs agree. Other clients' ambiguous fragments remain individually visible. The **New messages** list shows unread conversations and takes you directly to the sender.

### Group chat and SMS

Open **Chats → Group chat** for the configured announcement server. The HOTG preset selects the APRS Thursday group. Membership confirmation comes from the gateway. Group announcements and keepalives use the Internet route. **New SMS conversation** opens the phone or alias editor. Register a contact's gateway alias there or save the number locally. Each SMS packet repeats its destination prefix and can arrive as a separate text. Phone numbers and messages travel in public APRS packets. Recipients can subscribe at the [SMS gateway](https://aprs.wiki/).

### Independently hosted groups

In Settings, search for **Independent group**. Configure the same group name, shared key and seat list on participating stations. Use **Generate group key** on the first station and transfer it privately to the others. Each seat is one callsign-SSID and a reachable UDP endpoint, for example `N0CALL-1=10.0.0.10:40820`. Use addresses on a common private LAN or VPN. Each station binds its own listed endpoint. Enable the service and select the independent group under **Chats → Group chat**. Join before sending. The independent service supports two through eight configured stations.

Eligible stations advertise every 60 seconds. Each connected partition chooses its lowest eligible callsign. A graceful exit announces departure immediately. Three missed heartbeat intervals expire a station's lease. During a partition each side can record messages locally. On reconnection, stations reconcile the journal by sender and sequence and converge on one relay. History and membership survive restarts in the portable data folder. Group members share a key and trust one another. A working backup of the portable data folder preserves the station's sequence numbers.

Use **Chats** to return to the conversation list, then reopen a callsign. Read status and retry state persist with the database. Close the program before copying its folder for a consistent backup.

For a missing ACK, follow [message troubleshooting](../help/troubleshooting.md#message-stays-queued-or-no_ack). For group announcements, bulletins and email, see [messaging services](services.md).
