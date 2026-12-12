package com.histmersion.domain.catalogue.places

import munit.FunSuite

final class PlaceNameLangSuite extends FunSuite:
  test("a written language is trimmed and lower-cased"):
    assertEquals(Place.Name.Lang.written(" Sr-Latn "), Some(Place.Name.Lang("sr-latn")))
    assertEquals(Place.Name.Lang.written("en"), Some(Place.Name.Lang("en")))

  test("a written language that is empty or blank is none"):
    assertEquals(Place.Name.Lang.written(""), None)
    assertEquals(Place.Name.Lang.written(" \t "), None)

  test("a stored language is read as it was written, and the empty text is none"):
    assertEquals(Place.Name.Lang.stored("sr-Latn"), Some(Place.Name.Lang("sr-Latn")))
    assertEquals(Place.Name.Lang.stored(""), None)
