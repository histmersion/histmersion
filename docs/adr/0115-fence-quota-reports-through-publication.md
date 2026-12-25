# Fence quota reports through publication

Status: accepted for M9 S7's Q3 fence-and-stop decision.

A step token's read admission is insufficient for a quota report: the lease could expire or the run could stop
between admission and the database update. Token authority therefore has a publication bracket as well as a read
check. The durable step implementation holds the lease's shared lock and the run's row lock through the report,
then checks the lease and continuation again before returning. The current starter's permission intersection is
retained by the surface's token adapter. Model and tool network calls remain outside this short database bracket.

The token registry serializes publication with revocation and checks token expiry after the work. The quota
controller encloses authorization, pool writes and final checks in the same shared transaction, so an expiry
refusal rolls every window back. Unrestricted probe tokens retain their bounded lifetime; a person still needs
settings.write. A token-shaped bearer never falls back to human credentials.

Composition registers the existing typed REST-only operation and wraps it in maintenance admission. The controller
uses the production plan pool service and live plan policy. The strict input codec rejects unknown keys, including
inside windows. The new generated schema snapshot is additive; existing contracts and frozen run answers stay
unchanged. Shared database and in-memory contracts exercise HTTP reports, replacement tenures and expiry after
the write, with fake clocks and no paid calls.
