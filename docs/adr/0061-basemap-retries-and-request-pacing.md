# Basemap retries and request pacing

Date: 2026-12-11

## Decision

Basemap acquisition uses the configured retry count and request gap. It retries HTTP 429,
502, 503 and 504, and typed connection, timeout and name-resolution failures. Other HTTP
statuses, malformed requests, oversized responses, policy refusals, storage failures and
cancellation are terminal. Zero retries disables repeated requests.

The policy follows the original `JavaRangeHttp` and `HttpPolicy`: exponential delays start
at one second, and `Retry-After` seconds or HTTP dates override that delay. Negative waits
mean zero. An upstream wait above 300 seconds gives up rather than shortening the requested
pause. The policy uses the injected clock; tests replace sleeping through a narrow port.

Streamed requests retry only before a valid body begins. Body consumption is tracked across
redirect recursion, so a child failure cannot replay bytes into the outer request's writer.
A partial body discards its atomic temporary part and remains resumable on the next fetch.
Every attempt rechecks host/address admission and retains the pinned range and ETag.

Extraction gaps begin after response completion, including redirects and retries. The runtime
rate gate can defer its next entry on completion under the same lock as admission. ETOPO1 and
GEBCO retain their acquisition gates. Demand retries use their own rate gates and concurrency
permits; their interval remains measured between request starts. Cancellation is checked between
attempts, and interruption escapes while normal cleanup releases locks and permits.

## Evidence

Two acquisition regressions reproduced immediate failure after a temporary 503 or dropped
connection. Six pure policy cases cover status selection, retry bounds, exponential backoff,
numeric/date headers and excessive waits. Twelve acquisition cases cover exhaustion, disabled
retries, pinned streamed retries, truncated bodies, failure after a redirected append, safe
resumption, cancellation, interruption and independent demand pacing. An injected-clock case
reproduced a three-millisecond gap where ten were configured before completion deferral was
added. Two runtime gate cases check entry and completion deadlines.
