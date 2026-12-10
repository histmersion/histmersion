# 0051. Lossless WebP decoding belongs to the raster boundary

- Status: accepted
- Date: 2026-12-10

Terrain tiles carry numerical elevation in their colour channels. Decoding must retain
every channel, including RGB under transparent pixels. The format boundary already owns
PNG and Terrarium resampling; `Webp` adds a direct lossless VP8L reader there, without an
image runtime or a new dependency. Lossy and animated inputs return an unsupported-format
problem rather than being interpreted as elevation.

The reader checks RIFF chunk bounds, extended canvas dimensions, the lossless version and
the raster pixel budget before allocating image data. It decodes prefix codes, spatial
entropy groups, overlapping references and the colour cache, then reverses predictor,
colour, green and palette transforms. All cursor and output mutation stays local to the
decode call. Format failures leave through the method's `Either` boundary.

Unused entropy groups must still be read but are not retained. Retained prefix symbols
are bounded in proportion to the pixel budget, with a small fixed allowance for metadata.
Malformed code trees, references outside prior output and output overruns are format
problems. The decoder uses no global cache or mutable singleton.

The fixture generator is independent of the application. libwebp 1.6.0 encodes eighteen
images and verifies their original pixels. It also decodes eighteen controlled streams
into PNG references, covering every predictor, signed colour coefficients, entropy-group
switching, cache references and overlapping copies. Scala tests compare all pixels and
check framing, budgets, truncation, extended headers and damaged streams without calling
external programs in CI.

Reference: [WebP lossless bitstream specification](https://developers.google.com/speed/webp/docs/webp_lossless_bitstream_specification).
