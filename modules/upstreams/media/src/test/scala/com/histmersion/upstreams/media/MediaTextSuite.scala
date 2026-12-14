package com.histmersion
package upstreams.media

import munit.FunSuite

final class MediaTextSuite extends FunSuite:
  test("author HTML becomes bounded plain text with named and numeric entities"):
    assertEquals(
      MediaText.Html.plain(MediaText.Html("<a href='x'>Crafted  Author</a>"), MediaText.Limit(300)).plain,
      "Crafted Author"
    )
    assertEquals(
      MediaText.Html.plain(MediaText.Html("Tom &amp; Jerry &#233;&#x20AC; &nbsp;x"), MediaText.Limit(300)).plain,
      "Tom & Jerry é€ x"
    )
    assertEquals(MediaText.Html.plain(MediaText.Html("abcdefghijk"), MediaText.Limit(10)).plain, "abcdefghi…")
    assertEquals(MediaText.Html.plain(MediaText.Html("a"), MediaText.Limit(0)).plain, "…")
    assertEquals(MediaText.Html.plain(MediaText.Html("&#9999999;&#xFFFFFF;"), MediaText.Limit(300)).plain, "")

  test("remove tracking parameters and retain other parameters in their original order"):
    assertEquals(
      MediaText.Url.stripTracking(MediaText.Url("https://example.test/x?page=2&utm_source=a&size=3")).plain,
      "https://example.test/x?page=2&size=3"
    )
    assertEquals(
      MediaText.Url.stripTracking(MediaText.Url("https://example.test/x?UTM_source=a")).plain,
      "https://example.test/x"
    )
    assertEquals(MediaText.Url.stripTracking(MediaText.Url("https://example.test/x")).plain, "https://example.test/x")

  test("file titles become bounded link-safe names with a fallback"):
    assertEquals(
      MediaText.Title.safeName(MediaText.Title("File:Lions Gate (Mycenae).jpg")).plain,
      "Lions_Gate_Mycenae_.jpg"
    )
    assertEquals(MediaText.Title.safeName(MediaText.Title("File:")).plain, "file")
