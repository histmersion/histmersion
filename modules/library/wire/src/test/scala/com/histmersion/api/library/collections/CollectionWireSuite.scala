package com.histmersion
package api.library.collections

import api.library.Citekey

import com.github.plokhotnyuk.jsoniter_scala.core.{readFromString, writeToString}
import munit.FunSuite

final class CollectionWireSuite extends FunSuite:
  test("local metadata handoffs round trip dates, identifiers, formats and lending access"):
    val item = Collection.Provided(
      Collection.Id("7"),
      Collection.Metadata(
        title = Some(Collection.Text("A local atlas")),
        authors = Vector(Collection.Text("Ada Writer")),
        published = Some(Collection.Text("2001-01-02")),
        publisher = Some(Collection.Text("Crafted Press")),
        description = Some(Collection.Text("<p>A description.</p>")),
        tags = Vector(Collection.Text("maps")),
        identifiers = Map(Collection.Text("isbn") -> Collection.Text("9780000000000"))
      ),
      Vector(Collection.Text("pdf"), Collection.Text("epub")),
      Collection.Flag(literal = true)
    )
    val received = Collection.Receive(item, Some(Citekey("writer2001_atlas")))
    assertEquals(readFromString[Collection.Receive](writeToString(received)), received)
    val snapshot = Collection.Snapshot(Vector(item))
    assertEquals(readFromString[Collection.Snapshot](writeToString(snapshot)), snapshot)

  test("local collection inventories round trip with their reachability and capabilities"):
    val inventory = Collection.Listed(
      Vector(
        Collection.Info(
          Collection.Name("calibre"),
          Collection.Text("Calibre"),
          Collection.Text("local collection"),
          Vector(Collection.Text("read")),
          Collection.Flag(literal = true),
          Vector.empty
        )
      )
    )
    assertEquals(readFromString[Collection.Listed](writeToString(inventory)), inventory)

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
