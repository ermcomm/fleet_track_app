# GPSWOX and OsmAnd

## First test

1. The self-hosted instance shows OsmAnd active on port 6055. Confirm the
   **public HTTPS ingestion URL** with the server administrator. A domain
   and active listener alone do not establish TLS. If the listener speaks
   plain HTTP, use a trusted HTTPS reverse proxy forwarding POST bodies to
   the private listener. For example, `https://tracker.example.org/osmand/`
   could forward to the internal listener's root. Use the actual configured
   path. The dashboard/login URL and Teltonika port are unsuitable.
2. Create a separate test object. On a stopped phone, open **This Device →
   View / edit**, enter the exact Tracker ID and HTTPS address, including any
   non-default port. Leave automatic uploads off. Save. The manually entered
   IMEI is never used as a fallback. No device credentials are bundled.
3. Obtain a point with Start and Stop. Review **Send last point once** and
   confirm only if the point may be disclosed to that destination. A failed
   one-shot attempt does not create a pending row. When a backlog exists,
   **Retry oldest queued point** attempts one matching row instead.
4. Check the test object's history for the original timestamp, coordinates,
   speed, course and height. Compare with the phone. Verify server timezone
   and speed configuration. Check the same endpoint over cellular with Wi-Fi
   off. Only then enable uploads, save and press Start again.
5. Turn data off, record several points, then restore data while recording.
   Check delivery order, pending counts, server duplicates and oldest/newest
   timestamps. Stop pauses automatic sends. Restart requires driver action.

## Wire format and receipt

[OsmAnd form parameters](https://www.traccar.org/osmand/) are sent via HTTPS
POST. The body contains id, timestamp (original UTC epoch milliseconds),
lat, lon, accuracy (metres), and when supplied, speed (knots), bearing
(degrees) and altitude (WGS84 metres). Missing measurements are omitted.
The app does not forward the separate IMEI, session ID, source, mock flag
or optional uncertainty fields. Simulated points can be sent, so use a
dedicated object. Local receipt details include local context such as source.

The provisional acknowledgement is HTTP 200 with an empty body or plain OK.
Redirects, HTML, other codes and unknown replies do not clear pending points.
This follows the empty success response used by a
[reference decoder](https://github.com/traccar/traccar/blob/master/src/main/java/org/traccar/protocol/OsmAndProtocolDecoder.java).
The target GPSWOX version is unverified. A proxy returning an unrelated 200
can give a false acknowledgement. Validate against object history. The displayed
time is the phone's receipt time, separate from the original fix timestamp.
No command or arbitrary response body is executed or displayed.

## Delivery guarantees and limits

- Automatic upload is off by default. Each accepted point during an enabled
  trip is queued transactionally with the local append. The five-second
  minimum recording interval stays unchanged. No automatic history backfill.
- One request at a time in insertion order. Ten-second connection and read
  timeouts. Automatic failures retain the head row and retry after 5 seconds,
  doubling up to 5 minutes. Stop prevents further scheduling. An in-flight
  request can finish. Matching backlog resumes at the next enabled Start.
- Endpoint and Tracker ID scope both the queue and latest accepted receipt.
  Changing either parks earlier rows. Restore the exact settings to resume.
  Clearing history leaves deliveries alone. Clear upload data removes pending
  and acknowledged rows across all destinations. Clearing app data also loses them.
- A lost acknowledgement or process death can cause duplicates. Local row IDs
  do not provide server deduplication. Persistent rejections block newer points.
  No automatic expiry or queue size cap. Monitor free storage during outages.
  A storage failure can interrupt recording. Establish a fleet retention policy
  and server deduplication before rollout.
- Android selects the active network. No SIM-only enforcement. HTTPS uses the
  system trust store and hostname verification. Tracker IDs alone provide no
  strong authentication. Confirm authentication, access controls, rate limits
  and proxy log privacy before production. Never commit or log real identifiers,
  credentials or locations.

See [GPSWOX tracking ports](https://www.gpswox.com/en/user-manual/admin-panel-setup)
and [mobile tracker setup](https://www.gpswox.com/en/user-manual/apps-manual/mobile-gps-tracker).
