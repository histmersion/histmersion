# Retain system prompt hashes on durable attempts

Status: accepted for M9 S7's adopted attempt metadata contract.

The adopted agent_steps table already contains prompt_hash. The attempt projection now retains that column
through the domain, storage twins and public step record. Its SELECT column list remains single-sourced and
ordered with the nested tuple. The additional optional scalar uses Magnum's precompiled tuple codecs; the row
continues to use library-infra's fromTuple precedent, with separation checking enabled.

The production model adapter records SHA-256 of the exact rendered system prompt's UTF-8 bytes, matching master.
Retry feedback changes the user prompt and leaves this identifier unchanged. Reads preserve an existing hash
without recomputing it, including absence on older rows. Chimney carries it into the wire record, and shared
detail Markdown exposes it for comparing instructions across attempts. No schema migration or new dependency
is needed. The additive step-schema snapshot records the complete response shape; prior snapshots stay unchanged.
