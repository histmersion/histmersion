# Page media identifiers before fetching metadata

Date: 2026-12-14

Media listing first materializes the ordered page of asset identifiers, then joins those
identifiers to their metadata. Both stages use retrieval time descending with nulls last,
citekey in code-point order with nulls last, name in code-point order and uid. The final
order preserves the page independently of the join plan.

Sorting every projected metadata column made deep pages carry wide text and rights records
through the sort. On the restored copy, the offset-10000 plan had estimated width 554 and
reported 277 temporary blocks written and 248 read. The identifier page reduced pagination
width to 88 and removed temporary blocks; the final metadata sort contains only the page.
One measured warm HTTP deep-page request had spent 190.304 of its 192.728 ms inside SQL calls.

The exact count remains independent of offset, and target metadata is still fetched in one
batch for the selected identifiers. Every request executes its queries against the database.
No schema object, new index, result cache or PostgreSQL configuration change is involved.

The domain page retains that full count. Its wire projection preserves master's empty-page
quirk: an empty result carries total zero, the requested offset and no next page. This keeps
the existing HTTP answer while retaining the kernel paging contract inside the service.
The earlier proposed count correction is not adopted. REST, MCP and CLI share this projection.

The existing service twins and original HTTP oracle comparisons verify ordering and metadata.
The restored read runner checks the actual deep-page operation repeatedly against master,
including its complete ordered answer and the 100 ms limit.
