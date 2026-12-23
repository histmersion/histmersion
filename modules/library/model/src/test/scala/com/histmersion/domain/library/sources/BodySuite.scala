package com.histmersion
package domain.library.sources

import munit.FunSuite

final class BodySuite extends FunSuite:
  private def body = Body(
    Vector(
      Body.Chunk(Body.Chunk.Ord(0), Some(Body.Heading("Zqtell > The walls")), Body.Text("Ḫattuša 𐎀")),
      Body.Chunk(Body.Chunk.Ord(1), Some(Body.Heading("Zqtell > The harbour")), Body.Text("Tin.")),
      Body.Chunk(Body.Chunk.Ord(2), Some(Body.Heading("Zqtell > The walls")), Body.Text("Fell.")),
      Body.Chunk(Body.Chunk.Ord(3), None, Body.Text("Notes."))
    )
  )

  test("the text is the chunks in order, a blank line between them"):
    assertEquals(body.text, Body.Text("Ḫattuša 𐎀\n\nTin.\n\nFell.\n\nNotes."))

  test("the contents list each heading once, at its first chunk, with the characters under it"):
    assertEquals(
      body.toc,
      Vector(
        Body.Entry(Body.Heading("Zqtell > The walls"), Body.Chunk.Ord(0), Body.Chars(14)),
        Body.Entry(Body.Heading("Zqtell > The harbour"), Body.Chunk.Ord(1), Body.Chars(4))
      )
    )

  test("a character outside the basic plane counts once, as Postgres's length counts it"):
    assertEquals(Body.Text("𐎀").chars, Body.Chars(1))

  test("the part under a heading takes the chunks whose heading starts with it, ignoring case and spaces around it"):
    assertEquals(
      body.under(Body.Heading("  zqtell > THE WALLS ")).chunks.map(_.ord),
      Vector(Body.Chunk.Ord(0), Body.Chunk.Ord(2))
    )
    assertEquals(body.under(Body.Heading("the harb")), Body.empty)

  test("a slice reads the text from an offset in UTF-16 units, as master's offsets count, and says what is left"):
    val slice = body.text.sliced(from = Body.Offset(8), size = Body.Length(4))
    assertEquals(slice.text, Body.Text("𐎀\n\n"))
    assertEquals((slice.from, slice.next), (Body.Offset(8), Body.Offset(12)))
    assertEquals(slice.more, Some(Body.Length(19)))
    assertEquals(body.text.length, Body.Length(31))

  test("a slice past the end is empty; a negative offset starts at the beginning; the last slice has no more"):
    assertEquals(body.text.sliced(from = Body.Offset(99), size = Body.Length(5)).text, Body.Text(""))
    assertEquals(body.text.sliced(from = Body.Offset(-3), size = Body.Length(7)).text, Body.Text("Ḫattuša"))
    val last = body.text.sliced(from = Body.Offset(25), size = Body.Length(2147483647))
    assertEquals((last.text, last.next, last.more), (Body.Text("Notes."), Body.Offset(31), None))

  test("a stored scan is one chunk; an empty one is no body"):
    assertEquals(Body.whole(Body.Text("# Scan")).chunks.map(_.heading), Vector(None))
    assertEquals(Body.whole(Body.Text("")), Body.empty)

  test("trimming a workflow scan preserves interior spacing and excludes boundary whitespace before slicing"):
    val scan = Body.Text(" \n# Introduction\n\nTin.\n ").trimmed
    assertEquals(scan, Body.Text("# Introduction\n\nTin."))
    assertEquals(scan.sliced(Body.Offset(0), Body.Length(5)).text, Body.Text("# Int"))
    assertEquals(Body.Text(" \n\t").trimmed.converted, None)

  test("a read slices the part under a heading, or the whole text, from an offset, at most the cap by default"):
    val cap = Body.Length(4)
    val walls = body.read(Body.Asked(Some(Body.Heading("zqtell > the w")), None, None), cap)
    assertEquals((walls.text, walls.more), (Body.Text("Ḫatt"), Some(Body.Length(13))))
    val asked = body.read(Body.Asked(None, Some(Body.Offset(12)), Some(Body.Length(4))), Body.Length(1))
    assertEquals((asked.text, asked.next), (Body.Text("Tin."), Body.Offset(16)))
    val unasked = body.read(Body.Asked(None, Some(Body.Offset(-2)), Some(Body.Length(0))), cap)
    assertEquals(unasked.text, Body.Text("Ḫatt"))

  test("a scan shown drops the boilerplate headings and the one repeating the title, and folds a picture's text"):
    val scan = Body.Text(
      "# The Walls of Zqtell!\n## Research Article\n# Zqtell\n#\nText.\n" +
        "**--- Start of picture text ---**<br>\nA\n\nB\nC\n**--- End of picture text ---**<br>\nAfter."
    )
    assertEquals(
      scan.cleaned(Source.Title("The walls of  Zqtell")),
      Body.Text(
        "# Zqtell\n#\nText.\n" +
          """<details class="figtext"><summary>figure text</summary><div>A<br>B C</div></details>""" + "\nAfter."
      )
    )

  test("normalization rewrites converter figure paths without media storage"):
    val input = Body.Text(
      "# Article\n# A title!\n![one](</scratch/figures/a%20b.png> \"caption\")\n![two](figures/%2E%2E%2Fplot.png)\n![web](https://example.org/plot.png)\n"
    )
    val normalized = input.normalized(Source.Title("A title"))
    assertEquals(
      normalized,
      Body.Text("![one](assets/a-b.png \"caption\")\n![two](assets/plot.png)\n![web](https://example.org/plot.png)")
    )
    assertEquals(normalized.normalized(Source.Title("A title")), normalized)
