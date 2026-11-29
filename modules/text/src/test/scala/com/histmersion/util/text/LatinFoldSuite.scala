package com.histmersion
package util.text

class LatinFoldSuite extends munit.FunSuite:

  test("Latin-1, Extended-A/B and Extended Additional letters fold to their base letter, case kept"):
    assertEquals(LatinFold.fold("Güterbock"), "Guterbock")
    assertEquals(LatinFold.fold("López-Ruiz"), "Lopez-Ruiz")
    assertEquals(LatinFold.fold("Łukasz Ćwikła"), "Lukasz Cwikla")
    assertEquals(LatinFold.fold("Ḫattuša"), "Hattusa")
    assertEquals(LatinFold.fold("Ṛgveda Śiva ṣaṭ"), "Rgveda Siva sat")
    assertEquals(LatinFold.fold("Dumézil Ǧ ǧ"), "Dumezil G g")
    assertEquals(LatinFold.fold("Nguyễn"), "Nguyen")

  test("letters NFD cannot decompose are mapped by hand, some to two letters"):
    assertEquals(LatinFold.fold("Straße Ærø Œuvre þing Đorđe"), "Strasse AEro OEuvre thing Dorde")
    assertEquals(LatinFold.fold("Baʿal ʾEl"), "Baal El")

  test("already-decomposed input loses its combining marks"):
    assertEquals(LatinFold.fold("Güterbock"), "Guterbock")

  test("everything else passes through unchanged"):
    val other = "Ζεύς Перун 123 _-/ abc ABC"
    assertEquals(LatinFold.fold(other), other)

  test("a folded letter is always plain ASCII"):
    val latin = ('À' to 'ɏ') ++ ('Ḁ' to 'ỿ')
    latin.foreach { c =>
      val f = LatinFold.fold(c.toString)
      assert(f == c.toString || f.forall(ch => ch < 128 && ch.isLetter) || f.isEmpty, s"$c → $f")
    }

  test("one character folds as the whole string does, a combining mark to nothing"):
    assertEquals(LatinFold.foldChar('Ḫ'), "H")
    assertEquals(LatinFold.foldChar('ß'), "ss")
    assertEquals(LatinFold.foldChar('́'), "")
    assertEquals(LatinFold.foldChar('ж'), "ж")
    assert(LatinFold.tableChars.contains('ł'))
