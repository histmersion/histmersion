package com.histmersion.domain.catalogue.places.stored

import com.histmersion.domain.catalogue.places.Place
import munit.FunSuite

final class LangTextSuite extends FunSuite:
  test("no language is stored as the empty text, which reads back as none"):
    assertEquals(LangText.of(None), LangText(""))
    assertEquals(LangText("").lang, None)

  test("a language is stored as its text and reads back unchanged"):
    val en = Some(Place.Name.Lang("en"))
    assertEquals(LangText.of(en), LangText("en"))
    assertEquals(LangText.of(en).lang, en)
