# Host-owned CORE budget

Status: implemented on the M4 lane; Postgres contract execution is pending.

`UpstreamQuotaService` owns CORE spending, with a Postgres implementation, an in-memory twin and one contract suite
for both. `CoreQuota` makes the pure decisions. A reservation is persisted before permission to send is returned;
failed requests still spend it. `Composition.upstreamQuotas` is the same instance candidate search must use when
that caller is implemented. `Composition.upstreamBudgets` lends it to fetchers, and `Composition.fetchChain` supplies
that lender. Limits are a hot graph node; changing settings does not construct a fresh budget.

The existing `upstream_quota` row for `core` keeps UTC-day lookup and search tokens, the latest rate window and the
longest upstream block. Writes lock the row inside the service transaction; no HTTP call or pacing wait runs in
that transaction. Daily rollover resets spending and retains an unexpired block. As on master, recent minute slots
and pending download measurement are process-local. A restart reloads daily spending and upstream backoff.

A download reserves the configured lookup cost. Adjacent rate windows may correct that cost to the observed drop in
remaining tokens; an intervening reservation prevents attribution to that download. A failed reservation write
refuses the call. A failed observation write makes that lender refuse further calls for its lifetime.

SPI generation 5 adds hidden bearer headers and the four rate headers to a throttled failure. The host adds the
bearer scheme inside `Secret.map`; the plugin receives only a credential handle. A cross-host redirect drops the
header. Raw retry headers reach the budget so HTTP-date and CORE offset timestamps survive the HTTP boundary.

The upstream client reserves once and observes once per metered request. Its keyless lookup recording retains only
pagination, download URLs and output IDs, with no credentials or personal data.

The oa-core plugin preserves master's preference: ordinary download URLs first, then the configured maximum of
metered API output downloads. `Fetched.AfterCopies` lends the host a fallback. Only after every host copy fails does
`Guarded.completed` invoke that fallback under the same plugin identity, guard and context. There is at most one
fallback per fetch; a fallback returning another `AfterCopies` is rejected. This also keeps exceptions, linkage
errors, invalid PDFs and overruns inside the existing guard. Both the chain and the testkit use this completion path.

The plugin's own `api-key` credential reference wins over the legacy host setting. Only oa-core's host-side
`acquire.core.api-key` lookup treats that legacy setting as a literal secret; the plugin still receives a handle.
A blank credential setting is absent. Without a key, oa-core registers and misses as unconfigured, as on master.
