# 0053 — Separate demand request permits from cache mutation

`HttpBasemapFetch` previously held one layer lock throughout each demanded tile lookup, including
the network reads. This serialized different coordinates and made the configured on-demand
concurrency ineffective.

The model's demand policy now carries the existing configured concurrency. Each layer owns a fair
semaphore for HTTP range requests and its existing request-start rate gate. A permit covers pacing
and the complete HTTP exchange, including redirects. `finally` releases the permit when an
exchange fails or is interrupted. A configured value below one retains one permit, matching the
existing setting's effective minimum.

Cache discovery, reads, touches, writes and eviction retain a separate short lock. Network requests
run outside that lock. Remote archive initialization has its own lock so concurrent coordinates
share the parsed header and root directory. Immutable indexes can then serve independent requests
concurrently. Offline retry deadlines only move forward when concurrent requests fail.

A map holds only currently pending coordinates. One producer performs a missing tile's reads;
duplicate callers await its published result. The producer checks the cache again after claiming
the coordinate, closing the race with a completed previous producer. Its `finally` wakes waiters
and removes the pending entry even when an unexpected failure or interruption escapes. Waiters
whose producer did not publish an answer receive the existing safe upstream problem; their own
interruptions propagate. No background worker or unbounded completed-request map remains.

`BasemapDemandSuite` starts sixteen distinct coordinates together, requires two provider reads
to overlap and checks that the peak is exactly the configured two requests. Sixteen simultaneous
readers of one coordinate produce one provider read. A producer interruption propagates and a
subsequent request succeeds with the single configured permit. Existing restart, negative-entry
and eviction tests retain their coverage.
