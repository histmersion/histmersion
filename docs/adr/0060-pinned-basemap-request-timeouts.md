# Pinned basemap request timeouts

Date: 2026-12-11

## Decision

Basemap HTTP requests use `basemap.timeout-seconds`, independently of the shared outbound
client's default read timeout. The existing positive `Client.Seconds` type is decoded directly
from this setting. The basemap request builder supplies it for build listings, redirects,
range reads and streamed parts, including the source requests used by generated layers.

The pinned HTTP adapter honors `Request.timeout` for downloads and streams, as the ordinary
HTTP client already does. An absent override retains the client's read timeout. Socket timeout
conversion clamps to the JDK's positive integer limit before narrowing, using arithmetic that
cannot overflow. Existing failure outcomes and connection timeout behavior stay in place.

## Evidence

`PinnedTimeoutSuite` uses scoped loopback servers that delay either headers or body bytes.
Before this change both one-second overrides incorrectly succeeded after 1.5 seconds, while
the default and large-timeout control requests succeeded. After the fix the two overrides fail
and both controls still succeed. Basemap configuration tests reject zero and negative values.
`BasemapRangeSuite` traces a configured timeout through a listing, redirect, ranged plan and
streamed tile part. No new dependency or configuration key is introduced.
