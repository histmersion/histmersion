# Verify HTTP readiness before announcing the listener

Date: 2026-12-14

The server announces its listener after a bounded HTTP exchange with the bound address has
completed. Binding a socket alone does not establish that the HTTP pipeline can decode a
request and produce a response. Previously the announcement even preceded socket binding.

`HttpReadiness.checked` requests the existing `/api/health` operation. Its 200 response or a
configured 401/403 authentication refusal establishes that the HTTP, security and response
pipeline answers. Other responses fail startup. It uses `util.http` and its configured connection
and read timeouts, sends no credentials or body, and retains structured transport failures.
IPv4 and IPv6 wildcard binds are probed through their respective loopback addresses. A failure
stops the binding and returns the existing failed-server exit result.
The URI constructor takes the configured bind host and actual bound port; it handles IPv6
authority formatting without a hardcoded destination URL or manual URL interpolation.

The health controller reads already-established schema information. The restored-media fixture
runs the same check before publishing its port and asserts zero application SQL and zero media
service calls at that point. Each measured media request still performs its own SQL reads. The
report distinguishes first requests after HTTP readiness, twenty warm samples and servers which
have already served media traffic. Database-session initialization is recorded in ADR 0067.

On the restored 26,220-asset copy, an initial diagnostic unmatched-root probe reduced the first
media list request from the previously observed 159–271 ms to 80.171 ms. The first list still
performed three SQL calls. Earlier startup misses remain recorded in M7 acceptance and their
original reports. Acceptance of the production readiness check requires a fresh-process replay
and the complete slice gate, rather than treating that diagnostic experiment as final proof.

Three subsequent fresh processes showed that an unmatched 404 alone was insufficient: first
list requests took 181.865, 92.180 and 104.736 ms, and one first geo request took 105.172 ms.
The existing health operation also exercises authentication and JSON encoding before the
listener is announced. No media query or result is used to establish readiness.

`HttpReadinessSuite` checks exact requests, wildcard and IPv6 addressing, configured authentication
refusals, unexpected responses and structured timeout propagation. The PostgreSQL media oracle
exercises the real transport check with the production registry.
