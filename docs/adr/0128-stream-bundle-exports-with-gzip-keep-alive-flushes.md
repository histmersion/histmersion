# 0128. Stream bundle exports from the first byte, with gzip flushes while the entries are read

- Status: accepted
- Date: 2027-01-02

## Context

#139: a bundle export built the whole `.hmx` before it answered. On master a cold export passed tapir's 60 s idle cut
and the reply was empty; the CLI read with a 1 min timeout. On next the export staged a content-addressed archive on
the server, in a synchronous `POST /api/bundle`, and the CLI then downloaded it by digest. The request timeout is
1800 s, but a proxy's idle cut can still empty the reply, and the client sees nothing until the whole archive is built.

A bundle cannot simply be written as it is read. The `.hmx` is a gzip-compressed tar whose first entry is the manifest,
and the manifest lists every entry's line count, size and SHA-256, and every blob. The readers (`verify`, `upload`,
`import`) rely on that order: they check each entry against the manifest as it streams past, with bounded memory. So the
entries are staged to scratch files first, and the tar can only start once the last one has been read. Moving the
manifest to the end of the archive would change the format every existing bundle is written in, and every reader.

gzip allows empty deflate blocks. A sync flush (`GZIPOutputStream` created with `syncFlush = true`, then `flush()`)
writes the gzip header the first time, and afterwards an empty stored block of five bytes. Every gzip reader skips them,
`GZIPInputStream` and `tar xz` included, and the tar inside is unchanged.

## Decision

The export opens its gzip stream before it reads anything, flushes it at once (the gzip header leaves with the first
byte), and flushes it again after every page of records it stages (`StoredTar.packing`, `Packing.beat`;
`StoredBundles.write`). The tar follows once the manifest is known. The archive is a valid `.hmx` in the same format.

`POST /api/bundle` (`bundle_export`, `settings.write`) answers with that stream, of unknown length and chunked, and keeps
nothing on the server (`Output.Download.bytes` is optional for this). The former staging is `POST /api/bundle/stage`
(`bundle_stage`), which keeps the archive by its digest for `GET /api/bundles/{sha256}`. The CLI's `bundle export
--output` downloads the stream straight into its file.

A failure after the first byte cannot change the status any more. The producer fails, the server ends the chunked reply
without its last chunk, and the client reports the download as failed; the partial file also fails `bundle verify`.

We do not make the export a job that the client follows (`rewrite/research/web-wire.md` T7.6's first proposal). It
would keep a staged copy on the server for every export and add a second request, where a stream that keeps the
connection alive solves the empty reply with one.

## Consequences

The reply starts at once and never goes quiet for longer than one page of records takes to read, so no idle cut or read
timeout ends a long cold export. `BundleContractSuite` holds it: on a generated bundle of 40 pages, bytes have reached
the output before the last page is read, and the result verifies. The staged archive's bytes change (the flush blocks),
so its digest differs from before for the same content; the manifest's bundle id does not.

The entries themselves still arrive only after the last one has been read. A manifest at the end of the archive would
let them stream too; that is a format change, with a version and readers for both orders.

## Code

`modules/util/data/infra/src/main/scala/com/histmersion/util/data/exchange/StoredTar.scala` (`packing`, `Packed.beat`),
`StoredBundles.scala` (`write`, `stage`), `modules/util/data/wire/src/main/scala/com/histmersion/api/data/exchange/BundleOperations.scala`
(`Export`, `Stage`), `modules/operations/src/main/scala/com/histmersion/operations/registry/Registry.scala` (a streamed
reply of unknown length).
