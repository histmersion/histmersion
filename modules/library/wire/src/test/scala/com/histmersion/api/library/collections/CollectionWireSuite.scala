package com.histmersion
package api.library.collections

import com.github.plokhotnyuk.jsoniter_scala.core.{readFromString, writeToString}
import munit.FunSuite

final class CollectionWireSuite extends FunSuite:
  test("sync previews need no apply flag and explicit options round trip"):
    val preview = readFromString[Collection.Apply]("{}")
    assertEquals(preview.apply, None)
    assertEquals(preview.limit, None)
    val apply = readFromString[Collection.Apply]("""{"apply":true,"limit":3}""")
    assertEquals(apply.apply, Some(Collection.Flag(literal = true)))
    assertEquals(apply.limit, Some(Collection.Limit(3)))
    assertEquals(readFromString[Collection.Apply](writeToString(apply)), apply)

  test("collection and archive imports keep optional format and citekey absent"):
    val calibre = readFromString[Collection.Import]("""{"id":"7"}""")
    assertEquals(calibre.id, Collection.Id("7"))
    assertEquals(calibre.citekey, None)
    assertEquals(calibre.format, None)
    assertEquals(calibre.convert, None)
    val archive = readFromString[Archive.Import]("""{"id":"zqbook"}""")
    assertEquals(archive.id, Collection.Id("zqbook"))
    assertEquals(archive.citekey, None)
    assertEquals(archive.format, None)
