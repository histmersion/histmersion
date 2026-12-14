package com.histmersion
package api.media.assets

import kernel.boundary.text.Show.shown

import com.github.plokhotnyuk.jsoniter_scala.core.writeToString
import munit.FunSuite

final class IiifSuite extends FunSuite:
  test("encode the public URL and each source and filename path segment"):
    val id = Iiif.PublicUrl.id(
      Iiif.PublicUrl("https://images.example.test/prefix/"),
      Asset.Source("source2001_test"),
      Asset.Name("a b&c.png")
    )
    assertEquals(id.shown, "https://images.example.test/prefix/iiif/source2001_test/a%20b%26c.png")

  test("retain Image API 3 field names, advertised features and empty qualities"):
    val info = Iiif.Info.of(
      Iiif.Text("https://images.example.test/iiif/source2001_test/a.png"),
      Iiif.Dimension(40),
      Iiif.Dimension(30),
      context = Iiif.PublicUrl("http://iiif.io/api/image/3/context.json"),
      protocol = Iiif.PublicUrl("http://iiif.io/api/image")
    )
    val json = writeToString(info)
    assert(json.contains("\"@context\":\"http://iiif.io/api/image/3/context.json\""), json)
    assert(json.contains("\"extraQualities\":[]"), json)
    assert(json.contains("\"type\":\"ImageService3\""), json)
    assert(
      json.contains("\"extraFeatures\":[\"regionByPx\",\"sizeByW\",\"sizeByH\",\"sizeByWh\",\"sizeByForcedWh\"]"),
      json
    )
