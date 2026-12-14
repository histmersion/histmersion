# 0070 — Carry caller surfaces and declared tool argument names

Status: implemented locally in M7 S3.

A creating MCP operation must retain its actual caller surface even when it uses the HTTP operation in
process. Query argument names also belong to the declaration: semantic links keep REST's `target_type` and
`target_id` while their MCP arguments remain `targetType` and `targetId`.

The registry carries an immutable `Caller` containing the authenticated principal and calling surface.
Only the MCP adapter tags its forwarded request. The ordinary HTTP path defaults to REST; a client header
cannot supply this tag. Handlers that need attribution consume the caller, while existing handlers continue
to use its principal. There is no thread-local context, second link implementation or alternate permission
path. Read and write grants remain independently checked by their declared handlers.

`Catalogue.toolArgument` declares query argument spelling. The operation adapter uses the declaration in
both the advertised schema and forwarding. HTTP and generated CLI command descriptors retain their original
query names. Requested creator data is decoded strictly and parsed once against the kernel's names; all
independent malformed names are retained. The actual MCP surface takes precedence over an HTTP `via` hint.

The adapter contract checks schema names, required arguments and repeated query forwarding. Actual MCP link
calls check filtering, stored MCP attribution and deletion through the same service. The pinned-master MCP
sequence checks wording and stored rows. The create-tool split and generated CLI syntax are proposed wire
differences in migration §6; this decision does not imply their owner acceptance.
