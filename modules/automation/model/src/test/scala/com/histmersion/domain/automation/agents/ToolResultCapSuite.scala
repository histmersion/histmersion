package com.histmersion
package domain.automation.agents

import domain.automation.agents.AgentTool.Contribution
import kernel.Newtype

import io.github.iltotore.iron.constraint.any.Pure
import munit.FunSuite

final class ToolResultCapSuite extends FunSuite:
  private object Text extends Newtype[String, Pure]:
    def answer(text: String): Contribution.Answer = Contribution.Answer.lift.carried(carry(text))
    def written(answer: Contribution.Answer): String = unwrap(lift.carried(answer))
  private def caps(result: Int): ToolResultCap =
    ToolResultCap(ToolResultCap.Chars.lift.carried(Count.of(result)), ToolResultCap.Chars(4000), ToolResultCap.Rows(50))

  private object Count extends Newtype[Int, Pure]:
    def of(raw: Int): T = carry(raw)

  private def capped(text: String, max: Int, hint: ToolResultCap.Hint): String =
    Text.written(caps(max).capped(Text.answer(text), hint))

  test("a result within the cap is untouched; a longer one is cut at a line and says so"):
    assertEquals(capped("short", 100, ToolResultCap.Hint("x")), "short")
    assertEquals(capped("anything", 0, ToolResultCap.Hint("x")), "anything", "0 = no cap")
    val text = (1 to 400).map(line => s"line ${line.toString} of the result").mkString("\n")
    val cut = capped(text, 2000, ToolResultCap.Hint("ask for less"))
    assert(cut.length <= 2000, cut.length)
    assert(cut.endsWith("characters — ask for less_"), cut.takeRight(120))
    assert(cut.contains(s"of ${text.length.toString} characters"), cut.takeRight(120))
    val kept = cut.substring(0, cut.indexOf("\n\n_…cut at"))
    assert(text.startsWith(kept) && kept.endsWith("of the result"), "cut at a line break: " + kept.takeRight(40))

  test("a line longer than the cap is cut mid-line rather than shown empty"):
    val cut = capped("x" * 5000, 1000, ToolResultCap.Hint("h"))
    assert(cut.startsWith("x" * 500) && cut.length <= 1000, cut.length)

  test("chip links lose their targets; article links and wikilinks stay"):
    val markdown =
      "**Topics:** [pie religion](/#topic=pie_religion), [oral tradition](/#topic=oral_tradition)  \n" +
        "- [Dragon-Slayer](/article/dragon_slayer) cites [[watkins1995_dragon]]; see [a figure](http://h/x.png)"
    assertEquals(
      Text.written(caps(0).plain(Text.answer(markdown), ToolResultCap.Hint("h"))),
      "**Topics:** pie religion, oral tradition  \n- [Dragon-Slayer](/article/dragon_slayer) cites [[watkins1995_dragon]]; see [a figure](http://h/x.png)"
    )

  private def record: String =
    "# How to Kill a Dragon\n\n_[Calvert Watkins](/#author=Calvert%20Watkins) · 1995 · foundational_\n\n" +
      "**Topics:** [pie religion](/#topic=pie_religion)  \n**Regions:** [Anatolia](/#place=Anatolia)  \n" +
      "**Provenance:** archive_org  \n**Uid:** 01a102ee-d28a-75e8-9beb-7c8ee0d08957\n\nThe summary.\n\n" +
      "## Notes\n\n" + (1 to 300).map(line => s"Note line ${line.toString} about the book.").mkString("\n") +
      "\n\n## Findings (2)\n- The formula *gʷhen- dhgʷhim recurs.\n- It is Proto-Indo-European." +
      "\n\n## Mentioned in articles (1)\n- [Dragon-Slayer](/article/dragon_slayer)"

  private def source(text: String, max: Int): String = Text.written(caps(max).source(Text.answer(text)))

  test("a source record drops its identity lines and chip links"):
    val compact = source(record, 0)
    assert(!compact.contains("Uid:") && !compact.contains("Provenance:") && !compact.contains("/#topic"), compact)
    assert(
      compact.contains("_Calvert Watkins · 1995 · foundational_") &&
        compact.contains("**Regions:** Anatolia\n\nThe summary."),
      compact.take(400)
    )

  test("a record over the cap shortens its notes first: summary and findings arrive whole"):
    val compact = source(record, 0)
    val shortened = source(record, 4000)
    assert(shortened.length <= 4000, shortened.length)
    assert(
      shortened.contains("The summary.") && shortened.contains(
        "## Findings (2)\n- The formula *gʷhen- dhgʷhim recurs.\n- It is Proto-Indo-European."
      ),
      shortened
    )
    assert(shortened.contains("## Mentioned in articles (1)"), "room left: the mentions stay")
    assert(shortened.contains("get_source section=\"notes\""), "the notes say how to read them whole")
    assert(shortened.contains("Note line 1 about") && !shortened.contains("Note line 300 about"), "notes cut")
    assertEquals(source(record, compact.length), compact, "within the cap: untouched")

  test("with no room for the notes they are left out, then the mentions, then the rest is cut"):
    val tight = source(record, 700)
    assert(tight.length <= 700, tight.length)
    assert(tight.contains("characters of notes left out") || tight.contains("…cut at"), tight)
    val noNotes = source(record.replace("## Notes", "## Elsewhere"), 300)
    assert(noNotes.length <= 300 && noNotes.contains("section=\"findings\""), noNotes)

  test("the body slice is what was asked, else body-chars, and never more than the result cap allows"):
    val within = caps(8000)
    assertEquals(within.body(None), Some(ToolResultCap.Chars(4000)))
    assertEquals(within.body(Some(ToolResultCap.Chars(1200))), Some(ToolResultCap.Chars(1200)))
    assertEquals(within.body(Some(ToolResultCap.Chars(20000))), Some(ToolResultCap.Chars(7700)))
    assertEquals(caps(600).body(None), Some(ToolResultCap.Chars(500)))
    assertEquals(caps(0).body(None), Some(ToolResultCap.Chars(4000)))

  test("a query keeps at most its row cap, and every row when the cap is off"):
    assertEquals(caps(0).rows(Vector.range(0, 120)), Vector.range(0, 50))
    assertEquals(
      ToolResultCap(ToolResultCap.Chars(0), ToolResultCap.Chars(0), ToolResultCap.Rows(0)).rows(Vector.range(0, 120)),
      Vector.range(0, 120)
    )
