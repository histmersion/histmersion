# Persist demanded archive directories across restarts

Demanded archive reads retain the original cache layout: `remote/head.bin`, `remote/remote.json`
and `remote/leaf-<relative offset>-<length>.bin`, beside the separately bounded tile cache.
The JSON records the resolved URL, total size and ETag. The prefix contains at most the
format's 16 KiB prefix and obeys the configured HTTP response ceiling. Cached files are
size-checked before bounded reads; malformed metadata and prefixes are discarded.

The archive reader owns shared HTTP and storage access and returns a reader capability.
Its disk reads and atomic writes occur through the storage port. It serves header and root
ranges from the prefix, retains compressed leaf ranges, and always reads uncached tile data
through the pinned HTTP client. This keeps restart reuse from bypassing the provider's ETag
and size checks. Remote directory bytes are separate from the tile cache's LRU ceiling.

A changed provider version discards remote directories and opens the new version once.
A different resolved URL cannot reuse the previous URL's metadata. A failed disk write does
not publish the newly opened remote reader into the live state. The original archive and
already cached tiles remain independent of metadata refresh.

Status reads reuse the tile index without contacting HTTP. Missing-tile markers count as
entries with zero bytes; remote directories do not count toward tile usage. Only an active
offline retry pause has a timestamp. Available archives expose the original on-demand status
shape, with relative cache locations. A failed cache read becomes a basemap failure with safe
wording, preserving neither the filesystem path nor an underlying exception message.
