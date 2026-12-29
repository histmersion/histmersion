package com.histmersion
package api.personal

import kernel.boundary.text.Show.shown

import com.github.plokhotnyuk.jsoniter_scala.core.readFromString
import munit.FunSuite

final class PersonalMarkdownSuite extends FunSuite:
  private def bookmark: Bookmark = readFromString[Bookmark](
    """{"id":"0190a2b4-0000-7000-8000-000000000001","target":{"kind":"source","id":"beckman2003"},""" +
      """"title":"Beckman 2003","label":"read first","createdAt":"2026-12-05T10:15:30Z",""" +
      """"updatedAt":"2026-12-05T10:15:30Z"}"""
  )

  private def note: Note = readFromString[Note](
    """{"id":"0190a2b4-0000-7000-8000-000000000002","target":{"kind":"period","from":-1600,"to":-1200},""" +
      """"text":"\n  collapse and after\nmore","title":"Late Bronze","createdAt":"2026-12-05T10:15:30Z",""" +
      """"updatedAt":"2026-12-05T11:00:00Z"}"""
  )

  test("bookmarks list as master's lines: the label, the title, what is marked, when and the id"):
    assertEquals(
      PersonalOperations.markdown(PersonalOperations.Bookmarks, (None, None, None), Vector(bookmark)).shown,
      "**Bookmarks** — 1\n\n- **read first** (Beckman 2003) — source `beckman2003` · 2026-12-05 10:15 · " +
        "id `0190a2b4-0000-7000-8000-000000000001`"
    )
    assertEquals(
      PersonalOperations.markdown(PersonalOperations.Bookmarks, (None, None, None), Vector.empty).shown,
      "_No bookmarks._"
    )

  test("a note shows its target's span, when it was written and changed, and its text"):
    assertEquals(
      PersonalOperations.markdown(PersonalOperations.ShowNote, note.id, note).shown,
      "## Note on Late Bronze\n\n_period · 1600 BCE–1200 BCE · written 2026-12-05 10:15, changed 2026-12-05 11:00 · " +
        "id `0190a2b4-0000-7000-8000-000000000002`_\n\n\n  collapse and after\nmore"
    )

  private def marked(fields: String): Bookmark = readFromString[Bookmark](
    """{"id":"0190a2b4-0000-7000-8000-000000000003",""" + fields + ""","title":"Shown",""" +
      """"createdAt":"2026-12-05T10:15:30Z","updatedAt":"2026-12-05T10:15:30Z"}"""
  )

  private def line(bookmark: Bookmark): String =
    PersonalOperations.markdown(PersonalOperations.Bookmarks, (None, None, None), Vector(bookmark)).shown

  test("a mark that is no item is described as master's: its kind's words, degrees, zoom and years in eras"):
    val id = " · 2026-12-05 10:15 · id `0190a2b4-0000-7000-8000-000000000003`"
    assertEquals(
      line(marked(""""target":{"kind":"point","lat":37.97,"lon":23.72,"zoom":9.5,"from":-500,"to":-400}""")),
      "**Bookmarks** — 1\n\n- **Shown** — place on the map · 37.97° N, 23.72° E · 500 BCE–400 BCE" + id
    )
    assertEquals(
      line(marked(""""target":{"kind":"view","lat":-33.866,"lon":-151.2,"zoom":4.0,"from":1200,"to":1200}""")),
      "**Bookmarks** — 1\n\n- **Shown** — saved view · 33.87° S, 151.20° W · zoom 4 · 1200 CE" + id
    )
    assertEquals(
      line(marked(""""target":{"kind":"view","view":"tags=x","zoom":10.25},"label":"mine"""")),
      "**Bookmarks** — 1\n\n- **mine** — saved view · zoom 10.3" + id
    )
    assertEquals(
      line(marked(""""target":{"kind":"period","from":0,"to":14}""")),
      "**Bookmarks** — 1\n\n- **Shown** — period · 1 BCE–14 CE" + id
    )
    assertEquals(
      line(marked(""""target":{"kind":"goal","id":"g1"},"label":"mine"""")),
      "**Bookmarks** — 1\n\n- **mine** (Shown) — research goal `g1`" + id
    )

  test("a listed note is excerpted to its first line"):
    val listed = PersonalOperations.markdown(PersonalOperations.Notes, (None, None, None, None), Vector(note)).shown
    assert(listed.endsWith("\n  collapse and after"), listed)

  private def mark: ReadMark = readFromString[ReadMark](
    """{"kind":"source","id":"beckman2003","title":"Beckman 2003","read":true,""" +
      """"readAt":"2026-12-05T10:15:30Z","openedAt":"2026-12-04T09:00:00Z"}"""
  )

  private def opened: ReadMark = readFromString[ReadMark](
    """{"kind":"article","id":"hittites","title":"The Hittites","read":false,"openedAt":"2026-12-04T09:00:00Z"}"""
  )

  test("the reading list shows master's lines: the title, the item, when it was read and opened"):
    assertEquals(
      PersonalOperations.markdown(PersonalOperations.Reading, (None, None, None), Vector(mark, opened)).shown,
      "- **Beckman 2003** — source `beckman2003` · read 2026-12-05 10:15 · opened 2026-12-04 09:00\n" +
        "- **The Hittites** — article `hittites` · not read yet · opened 2026-12-04 09:00"
    )
    assertEquals(
      PersonalOperations.markdown(PersonalOperations.Reading, (None, None, None), Vector.empty).shown,
      "_Nothing marked._"
    )
    val request = readFromString[ReadMark.Set]("""{"kind":"source","id":"beckman2003","read":true}""")
    assertEquals(
      PersonalOperations.markdown(PersonalOperations.MarkRead, request, mark).shown,
      "**Beckman 2003** — source `beckman2003` · read 2026-12-05 10:15 · opened 2026-12-04 09:00"
    )

  test("an unread page names how many it shows of the total, from where, and each row's authors and year"):
    val page = readFromString[UnreadPage](
      """{"rows":[{"kind":"source","id":"beckman2003","title":"Beckman 2003","authors":["Gary Beckman"],""" +
        """"year":2003},{"kind":"source","id":"anon","title":"Anonymous","authors":[]}],"total":12,"offset":4}"""
    )
    assertEquals(
      PersonalOperations.markdown(PersonalOperations.Unread, (None, None, None), page).shown,
      "**Unread** — 2 of 12, after the first 4\n\n" +
        "- **Beckman 2003** — source `beckman2003` · Gary Beckman · 2003\n" +
        "- **Anonymous** — source `anon`"
    )
    val beyond = readFromString[UnreadPage]("""{"rows":[],"total":12,"offset":0}""")
    assertEquals(
      PersonalOperations.markdown(PersonalOperations.Unread, (None, None, None), beyond).shown,
      "_Nothing unread here; 12 in all._"
    )

  test("the boards' marks list every board, its count where it has one, when it was seen and whether it is new"):
    val counters = readFromString[Seen.Counters](
      """{"boards":[{"key":"goals","count":null,"latest":"2026-12-04T09:00:00Z","seen":null,"fresh":true},""" +
        """{"key":"tasks","count":5,"latest":null,"seen":"2026-12-04T09:30:00Z","fresh":false}]}"""
    )
    val shown = "**Seen**\n\n- goals: not yet · new\n- tasks · 5: seen 2026-12-04 09:30"
    assertEquals(
      PersonalOperations
        .markdown(PersonalOperations.MarkSeen, (Seen.Board("tasks"), Seen.Mark(at = None)), counters)
        .shown,
      shown
    )
    assertEquals(PersonalOperations.markdown(PersonalOperations.Counters, (), counters).shown, shown)
