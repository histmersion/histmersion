# Independent WebP fixtures

`tools/refactor/MakeWebpFixtures.py` generates these files without application code or live
data. Regeneration requires the `cwebp` and `dwebp` tools from libwebp; the committed files
keep the Scala tests independent of those executables.

The nine source images cover solid colour, palettes of 2/4/16/32 colours, gradients,
transparency, repetition and distinct image regions. libwebp 1.6.0 encodes each with methods
0 and 6, using lossless mode and exact transparent RGB values. Its decoder checks all 18
answers against the original pixels.

Eighteen controlled streams exercise each of the 14 predictor modes and signed colour
coefficients. The generator constructs the documented single-symbol prefix codes, then
uses libwebp's decoder to produce their PNG references. These cover border pixels,
channel overflow and clamping independently of this repository's decoder. Three streams
exercise entropy-group switching, colour-cache lookup after a literal and an overlapping
back-reference, including their normal prefix-code descriptions.

There are 36 WebP inputs and 27 PNG references. `WebpSuite` compares every pixel, including
transparent RGB, and checks container framing, budgets, damaged streams and extended headers.
