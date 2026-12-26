package com.histmersion
package domain.media.assets

import munit.FunSuite

final class MimeSniffSuite extends FunSuite:
  private def of(bytes: Int*): Bytes = Bytes.from(bytes.map(_.toByte).toVector)

  private def text(written: String): Bytes = Bytes.from(written.map(_.toByte).toVector)

  test("a figure's type is read from its bytes: the raster signatures and SVG"):
    assertEquals(Mime.sniffed(of(0x89, 0x50, 0x4e, 0x47, 0x0d, 0x0a, 0x1a, 0x0a, 0)), Mime("image/png"))
    assertEquals(Mime.sniffed(of(0xff, 0xd8, 0xff, 0xe0)), Mime("image/jpeg"))
    assertEquals(Mime.sniffed(text("GIF89a")), Mime("image/gif"))
    assertEquals(Mime.sniffed(text("RIFF\u0000\u0000\u0000\u0000WEBPVP8 ")), Mime("image/webp"))
    assertEquals(Mime.sniffed(of(0x49, 0x49, 0x2a, 0x00)), Mime("image/tiff"))
    assertEquals(Mime.sniffed(text("  <svg xmlns=\"http://www.w3.org/2000/svg\"/>")), Mime("image/svg+xml"))
    assertEquals(Mime.sniffed(text("<?xml version=\"1.0\"?><svg/>")), Mime("image/svg+xml"))

  test("anything else, HTML above all, is opaque bytes whatever the client said"):
    assertEquals(Mime.sniffed(text("<html><script>alert(1)</script></html>")), Mime("application/octet-stream"))
    assertEquals(Mime.sniffed(text("<?xml version=\"1.0\"?><html/>")), Mime("application/octet-stream"))
    assertEquals(Mime.sniffed(of()), Mime("application/octet-stream"))
    assertEquals(Mime.sniffed(of(0x89, 0x50)), Mime("application/octet-stream"))
