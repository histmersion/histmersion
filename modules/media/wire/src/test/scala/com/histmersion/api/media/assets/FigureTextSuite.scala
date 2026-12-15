package com.histmersion
package api.media.assets

import kernel.boundary.text.Show.shown

import munit.FunSuite

final class FigureTextSuite extends FunSuite:
  test("absolute image URLs retain the public prefix and encode the source key"):
    val text = FigureText("![Map](assets/map.png \"A map\") ![Other](https://other.example.test/map.png)")
    val shown = text.absolute(Asset.Source("a b/é"), Iiif.PublicUrl(" https://images.example.test/prefix/ "))
    assertEquals(
      shown.shown,
      "![Map](https://images.example.test/prefix/source/a%20b%2F%C3%A9/assets/map.png \"A map\") " +
        "![Other](https://other.example.test/map.png)"
    )
    assertEquals(
      shown.absolute(Asset.Source("a b/é"), Iiif.PublicUrl("https://images.example.test/prefix")).shown,
      shown.shown
    )

  test("only image targets with the canonical assets prefix are made absolute"):
    val text = FigureText("[text](assets/map.png) ![](figures/raw.png) ![](assets/a-b.png) ![](../assets/map.png)")
    assertEquals(
      text.absolute(Asset.Source("zq_note"), Iiif.PublicUrl("https://images.example.test")).shown,
      "[text](assets/map.png) ![](figures/raw.png) ![](https://images.example.test/source/zq_note/assets/a-b.png) ![](../assets/map.png)"
    )
