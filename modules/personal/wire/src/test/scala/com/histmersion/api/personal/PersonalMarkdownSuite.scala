package com.histmersion.api.personal

import com.github.plokhotnyuk.jsoniter_scala.core.readFromString
import com.histmersion.kernel.boundary.text.Show.shown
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
      "## Note on Late Bronze\n\n_period · -1600–-1200 · written 2026-12-05 10:15, changed 2026-12-05 11:00 · " +
        "id `0190a2b4-0000-7000-8000-000000000002`_\n\n\n  collapse and after\nmore"
    )

  test("a listed note is excerpted to its first line"):
    val listed = PersonalOperations.markdown(PersonalOperations.Notes, (None, None, None, None), Vector(note)).shown
    assert(listed.endsWith("\n  collapse and after"), listed)
