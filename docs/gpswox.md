# GPSWOX integration plan

## Current boundary

This build records locally only. There is no configured GPSWOX endpoint, API
client, socket, background uploader or delivery status. GPS acquisition and
recording do not require a data SIM. The SIM supplies internet connectivity for
the later upload stage, independently of GPS reception.

GPSWOX documents tracker-specific server ports and identifiers. The instance's
enabled ingestion protocol must be confirmed before implementing a sender; do
not assume an arbitrary JSON POST to its web/API URL will ingest positions.
See [tracker configuration](https://www.gpswox.com/en/user-manual/gps-device-activation-manual)
and [tracking-port administration](https://www.gpswox.com/en/user-manual/admin-panel-setup).

## Inputs required before transmission

- The instance hostname/address and enabled tracker ingestion protocol/port.
- Transport and security requirements: HTTPS/TLS, TCP/UDP, credentials or other
  device authentication; confirm the actual instance supports the chosen path.
- The device identifier registered in GPSWOX and how a phone maps to a vehicle.
  Use a provisioned identifier; do not assume access to hardware IMEI is needed.
- Exact payload, acknowledgement and timestamp format, and the units expected for
  speed, heading, altitude and accuracy. Preserve nullable measurements explicitly.
- Whether the server accepts source, uncertainty and mock flags, and how it
  treats delayed/out-of-order fixes and duplicate messages.
- Required reporting interval, offline capacity, retry policy, and desired use
  of cellular versus Wi-Fi. Android normally routes over its active network;
  strict SIM-only routing would be a separate requirement.

No credentials or real server identifiers belong in source control.

## Proposed next-stage flow

```text
Accepted fix -> transactional durable outbox -> protocol encoder -> GPSWOX
                         ^                             |
                         +--- retry / acknowledgement -+
```

Record the original fix timestamp and a stable message ID before transmission.
Retain unsent data through outages and process restarts, retry with backoff, and
mark delivered only according to the protocol's acknowledgement semantics. Design
idempotency where supported; do not promise exactly-once delivery without a server
contract. Network work must not block location collection or UI rendering.

The current rolling 1,000-point log **must not become an outbox unchanged**: its
retention pruning deliberately discards old points without delivery checks. Add
schema migrations, acknowledgement state and an explicit capacity policy first.

Integration validation should cover no SIM/data outage, reconnection and backlog,
partial sends, server rejection, timeout, duplicate retry, clock changes, unit
conversion and GPS/network transitions. Verify actual received locations, speed,
course and altitude in the target GPSWOX instance before calling it integrated.
