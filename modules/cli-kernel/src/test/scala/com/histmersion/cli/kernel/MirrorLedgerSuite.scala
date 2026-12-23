package com.histmersion
package cli.kernel

import munit.FunSuite

final class MirrorLedgerSuite extends FunSuite:
  private val ledger = MirrorLedger.empty.recorded(relative = "sources/a.md", text = "as exported")

  private def fate(relative: String, existing: Option[String]): MirrorLedger.Fate =
    ledger.fate(relative = relative, existing = existing, rendered = "new")

  test("a missing note, one left as exported and one already equal to the new text are replaced"):
    assertEquals(fate(relative = "sources/a.md", existing = None), MirrorLedger.Fate.Replace)
    assertEquals(fate(relative = "sources/a.md", existing = Some("as exported")), MirrorLedger.Fate.Replace)
    assertEquals(fate(relative = "sources/b.md", existing = Some("new")), MirrorLedger.Fate.Replace)

  test("a note edited since the last export, or one no export wrote, is kept"):
    assertEquals(fate(relative = "sources/a.md", existing = Some("edited")), MirrorLedger.Fate.Keep)
    assertEquals(fate(relative = "sources/b.md", existing = Some("someone's")), MirrorLedger.Fate.Keep)

  test("an old name is removed only when it is as the last export wrote it"):
    assertEquals(ledger.removal("sources/a.md", existing = Some("as exported")), MirrorLedger.Fate.Replace)
    assertEquals(ledger.removal("sources/a.md", existing = Some("edited")), MirrorLedger.Fate.Keep)
    assertEquals(ledger.removal("sources/b.md", existing = Some("anything")), MirrorLedger.Fate.Keep)
    assertEquals(ledger.removal("sources/b.md", existing = None), MirrorLedger.Fate.Replace)

  test("the ledger reads back what it writes, in path order, and skips lines it cannot read"):
    val two = ledger.recorded(relative = "concept/z.md", text = "z").forgotten("missing.md")
    assertEquals(MirrorLedger.parsed(two.written), two)
    assert(two.written.startsWith(MirrorLedger.digest("z") + "\tconcept/z.md\n"), two.written)
    assertEquals(MirrorLedger.parsed("garbage\nshort\tpath\n" + two.written), two)
    assertEquals(two.forgotten("concept/z.md"), ledger)
    assertEquals(MirrorLedger.digest("as exported").length, 64)
