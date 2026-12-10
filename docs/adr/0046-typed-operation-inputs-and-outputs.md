# 0046. Build operation endpoints from typed inputs and outputs

- Status: accepted
- Date: 2026-12-07

## Context

An operation must define REST, MCP, CLI and browser behavior in one place. Traversing an already composed Tapir
endpoint cannot recover its input and output types: Tapir's parameter combination and splitting functions carry
`Params` and `Any`. The owner requires removing every written cast, without introducing a macro that hides one.

## Decision

An operation declares an `Exchange[I, O]`, containing its method, `Input[I]` and `Output[O]`. The exchange builds the
Tapir endpoint consumed by REST, documentation, MCP schema generation and CLI discovery. Typed input adapters retain
the original path, query and string-body codecs and use those same codecs for MCP argument decoding and browser
request encoding. Output adapters decode declared bodies, headers, status codes and empty output directly.

Inputs support individual values, pairs, triples, quadruples, quintuples, sextuples and explicit typed mappings. Their composition keeps
ordinary typed values throughout; it never interprets Tapir's erased composition functions. Each leaf's name,
description, schema and codec are declared once. Fixed path segments are shared by the generated endpoint and the
encoded request. Stored decoding, encoding and mapping functions are pure under capture checking.

Outputs compose through typed pairs and flattened tuples too. `Output.Reply` preserves raw bytes,
response headers and the status code, so binary basemap tiles use their actual body type and
metadata. String-only callers construct its UTF-8 text form. No output codec is recovered by
traversing an erased endpoint tree.

Document transfers retain typed byte-buffer and multipart codecs before they are combined into a
Tapir body alternative. `Input.Entity` carries the raw representation separately from text, so a
multipart value is decoded by its multipart codec and a binary value by its byte-buffer codec.
The first alternative remains the encoder's choice, matching Tapir. Fixed output status codes and
headers compose before or after a value without introducing unit fields in its tuple. They are
checked when decoding the response. The existing browser fetcher carries text only; its encoder
refuses a binary or multipart request instead of silently omitting its payload.

## Consequences

Every operation must supply a supported typed input and output shape. A new shape needs a typed adapter before it
can become an operation. Existing server-only Tapir endpoints may still use `Operation.answering`; they are not
interpreted by the client or MCP argument reader. The common error output remains the existing status and JSON
`Error` contract. No dependency edge, allow-list entry or enforcement rule changes for this redesign.

The JSON initialization-sentinel problem is separate. Its Kindlings replacement follows the owner's approved
dependency edge in PR #424; this exchange redesign changes no dependency policy.
