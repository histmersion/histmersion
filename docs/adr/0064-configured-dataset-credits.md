# Configured dataset credits on every client surface

Date: 2026-12-11

## Decision

The data area owns the dataset-credit records. The stock `histmersion.data.credits` list
retains all seventeen records from the original service, in their original order, including
each source URL, optional licence URL, attribution and map-display flag. Source and licence
links are configuration data rather than constants compiled into a client.

The read operation requires instance-read permission and is exposed as
`GET /api/data/credits`, MCP `data_credits` and CLI `data credits`. These projections call
one controller. JSON preserves every field; Markdown links the dataset and licence names
and displays usage and attribution. The CLI discovers the operation through the existing
command catalogue. This operation supplies the original client's embedded dataset table
from the server, so clients receive the same configured credits.

The settings catalogue documents the new key and its `HISTMERSION_DATA_CREDITS` override.
It marks changes as requiring a restart because composition reads the records at startup.
The configuration adapter finds an override after a multiline default and accepts a HOCON
or JSON array of records. Existing comma-separated text-list overrides retain their behavior;
malformed structured lists are refused as mistyped settings.

The model, configuration and wire layers retain their own types. Their fields cross layers
through the existing typed newtype lifts. The pinned Scala compiler reports the fatal
warning `Missing symbol position (defaulting to position 0): method _1` when Chimney
derives either the collection wrapper conversion or each credit conversion. Explicit
construction with typed lifts avoids that compiler path without unchecked primitives,
compiler suppressions, additional libraries or architecture edges. Configuration readers,
JSON codecs and schemas remain derived through Kindlings.

## Evidence

`BasemapCreditsOracleSuite` compares all seven fields of all seventeen rows with the
unchanged original acquisition/licence record. It calls both the shared handler and the
mounted HTTP endpoint, checks the generated CLI catalogue and compares the MCP answer
with the same operation's Markdown. The empty-credit implementation failed this comparison
before the stock configuration was populated. `CreditSuite` checks the wire record and
both source and licence links on JVM and Scala.js.

This establishes dataset-credit parity. Basemap data-registry and storage-report parity
remain separate requirements; S5b is not met by this change alone.
