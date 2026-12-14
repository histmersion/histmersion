package com.histmersion
package domain.media.covers

import domain.media.assets.{Asset, Name}

import munit.FunSuite

final class OpenLibrarySuite extends FunSuite:
  private val isbn = CoverChoice.Key.Isbn(CoverChoice.Isbn("9781234567890"))
  private val oclc = CoverChoice.Key.Oclc(CoverChoice.Oclc("42"))
  private val settings = OpenLibrary.Settings(
    OpenLibrary.BaseUrl("https://covers.example.test/"),
    OpenLibrary.BaseUrl("https://pages.example.test/"),
    OpenLibrary.Size(" large "),
    OpenLibrary.Size(" medium ")
  )

  test("ISBN and OCLC covers retain master's request, page and stored identity shapes"):
    assertEquals(
      OpenLibrary.BaseUrl.cover(settings.images, isbn, settings.size),
      Asset.Url("https://covers.example.test/b/isbn/9781234567890-L.jpg?default=false")
    )
    assertEquals(
      OpenLibrary.BaseUrl.cover(settings.images, oclc, settings.thumbSize),
      Asset.Url("https://covers.example.test/b/oclc/42-M.jpg?default=false")
    )
    assertEquals(
      OpenLibrary.BaseUrl.page(settings.pages, isbn),
      Asset.Url("https://pages.example.test/isbn/9781234567890")
    )
    assertEquals(
      OpenLibrary.BaseUrl.page(settings.pages, oclc),
      Asset.Url("https://pages.example.test/search?q=oclc%3A42")
    )
    assertEquals(
      OpenLibrary.original(settings, isbn),
      Asset.Url("https://covers.example.test/b/isbn/9781234567890-L.jpg")
    )
    assertEquals(OpenLibrary.Key.stored(isbn), Asset.Key("isbn:9781234567890"))
    assertEquals(OpenLibrary.Key.stored(oclc), Asset.Key("oclc:42"))
    assertEquals(OpenLibrary.Key.name(isbn), Name("cover-isbn-9781234567890.jpg"))
    assertEquals(OpenLibrary.Key.property(oclc), OpenLibrary.Text("oclc"))
