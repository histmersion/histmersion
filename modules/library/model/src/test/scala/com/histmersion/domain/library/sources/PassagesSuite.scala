package com.histmersion.domain.library.sources

import com.histmersion.domain.kernel.problem.{Outcome, Problem}
import com.histmersion.domain.library.Citekey
import java.time.{Clock, Instant, ZoneId, ZoneOffset}
import java.util.concurrent.atomic.AtomicLong
import munit.FunSuite

final class PassagesSuite extends FunSuite:
  private def citekey: Citekey = Citekey("zqbody2020_x")

  private def chunks: Body = Body(
    Vector(
      Body.Chunk(Body.Chunk.Ord(0), None, Body.Text("Preamble line about nothing.")),
      Body.Chunk(
        Body.Chunk.Ord(1),
        Some(Body.Heading("Theseus")),
        Body.Text("Theseus was buried on Skyros.\nCimon brought the bones back to Athens.")
      ),
      Body.Chunk(
        Body.Chunk.Ord(2),
        Some(Body.Heading("Theseus > Cult")),
        Body.Text("The Theseia honoured him.\n\nAt Ḫattuša nothing like it is known; Güterbock said so.")
      )
    )
  )

  private def one(text: String): Body = Body(Vector(Body.Chunk(Body.Chunk.Ord(0), None, Body.Text.of(text))))

  private def limits(context: Int, shown: Int, most: Int): Passages.Limits = Passages.Limits(
    shown = Passages.Count.of(shown),
    maxShown = Passages.Count(50),
    context = Body.Length.of(context),
    maxContext = Body.Length(3000),
    maxMatches = Passages.Count.of(most),
    time = Passages.Millis(2000L)
  )

  private def fixed: Clock = Clock.fixed(Instant.parse("2026-12-05T10:00:00Z"), ZoneOffset.UTC)

  final private class Ticking(step: Long) extends Clock:
    private val now = AtomicLong(0L)
    override def getZone: ZoneId = ZoneOffset.UTC
    override def withZone(zone: ZoneId): Clock = this
    override def instant: Instant = Instant.ofEpochMilli(millis)
    override def millis: Long = now.addAndGet(step)

  private def search(
      query: String,
      form: Passages.Form = Passages.Form.Literal,
      body: Body = chunks,
      settings: Passages.Limits = standard,
      clock: Clock = fixed
  ): Either[Vector[Problem], Passages] =
    Passages
      .found(
        citekey = citekey,
        body = body,
        asked = Passages.Asked(Passages.Query.of(query), form, shown = None, context = None),
        limits = settings,
        clock = clock
      )
      .left
      .map(_.toVector)

  private def standard: Passages.Limits = limits(context = 600, shown = 10, most = 10000)

  private def around(context: Int): Passages.Limits = limits(context = context, shown = 10, most = 10000)

  private def passages(query: String, body: Body = chunks, settings: Passages.Limits = standard): Passages =
    search(query, body = body, settings = settings).fold(problems => fail(problems.toString), identity)

  private def matched(passage: Passages.Passage): Vector[String] =
    passage.spans.map(span => passage.text.plain.substring(span.start.index, span.end.index))

  private def first(found: Passages): Passages.Passage =
    found.shown.headOption.getOrElse(fail("no passage was shown"))

  private def matches(found: Passages): Int = found.matches.number

  test("a literal match ignores case and reports the offset a body slice reads from"):
    val found = passages("skyros")
    assertEquals((found.matches, found.total), (Passages.Count(1), Passages.Count(1)))
    val passage = first(found)
    assertEquals(
      chunks.text.sliced(from = passage.from, size = passage.text.length).text,
      passage.text,
      "the body sliced at the offset starts with the passage"
    )
    assertEquals(matched(passage), Vector("Skyros"))
    assertEquals(passage.heading, Some(Body.Heading("Theseus")))
    assertEquals(found.searched, chunks.text.length)

  test("a literal query is neither a pattern nor stemmed"):
    assertEquals(matches(passages("Skyr.s")), 0)
    assertEquals(matches(passages("bone")), 1)
    assertEquals(matches(passages("(nothing")), 0)
    assertEquals(matches(passages("nothing.")), 1)

  test("a phrase matches across a line break and any run of white space"):
    assertEquals(matched(first(passages("Skyros.   Cimon"))), Vector("Skyros.\nCimon"))

  test("accents are optional: a plain query finds the transliteration, an accented one the plain text"):
    assertEquals(matched(first(passages("hattusa"))), Vector("Ḫattuša"))
    assertEquals(matches(passages("Guterbock")), 1)
    assertEquals(matches(passages("Thêseus")), 1)

  test("a decomposed combining mark belongs to the match; folded offsets map back to the original"):
    assertEquals(matched(first(passages("guterbock", body = one("x Gu\u0308terbock y")))), Vector("Gu\u0308terbock"))
    assertEquals(matched(first(passages("u", body = one("au\u0308b")))), Vector("u\u0308"))

  test("OCR typography: curly quotes, dashes, ligatures and soft hyphens match their plain forms"):
    val body = one("Theseus\u2019 bones \u2014 the \ufb01rst cult, a Bronze Age\u00ad hero")
    assertEquals(matches(passages("Theseus' bones - the first", body = body)), 1)
    assertEquals(matches(passages("Age hero", body = body)), 1)

  test("a pattern ignores case, anchors at line ends, and an empty match is no hit"):
    def counted(query: String): Option[Passages.Count] = search(query, Passages.Form.Pattern).toOption.map(_.matches)
    assertEquals(counted("^cimon"), Some(Passages.Count(1)))
    assertEquals(counted("^the"), Some(Passages.Count(2)))
    assertEquals(counted("these(us|ia)|cimon"), Some(Passages.Count(3)))
    assertEquals(counted("x*"), Some(Passages.Count(0)))

  test("a malformed pattern is a usage problem naming where it broke; the same text taken literally is no pattern"):
    assertEquals(
      search("(unclosed", Passages.Form.Pattern),
      Left(
        Vector(
          Passages.Problem.Malformed(
            query = Passages.Query("(unclosed"),
            at = Some(Passages.Count(9)),
            reason = Passages.Reason("Unclosed group")
          )
        )
      )
    )
    assertEquals(Passages.Problem.Unasked.outcome, Outcome.Usage)
    assertEquals(search("(unclosed").map(_.matches), Right(Passages.Count(0)))

  test("an empty or blank query is refused"):
    assertEquals(search("   "), Left(Vector(Passages.Problem.Unasked)))

  test("a pattern still running when its time is up is refused"):
    assertEquals(
      search("(.*a){12}x", Passages.Form.Pattern, body = one("a" * 28 + "!"), clock = Ticking(step = 51L)),
      Left(Vector(Passages.Problem.Slow(Passages.Query("(.*a){12}x"), Passages.Millis(2000L))))
    )

  test("context: whole lines when a line break is in reach, else whole words, never past the budget"):
    val words = one((1 to 400).map(number => s"w$number").mkString(" "))
    val around = first(passages("w200", body = words, settings = this.around(100)))
    assert(around.text.plain.length <= 104, around.text.plain.length)
    assert(around.text.plain.split(' ').forall(_.matches("""w\d+""")), around.text)
    assert(around.text.plain.contains("w200"))
    val line = first(passages("bones", settings = this.around(60)))
    assertEquals(line.text, Body.Text("Cimon brought the bones back to Athens."))
    assertEquals(chunks.text.sliced(from = line.from, size = line.text.length).text, line.text)
    assertEquals(first(passages("Skyros", settings = this.around(0))).text, Body.Text("Skyros"))

  test("passages never overlap and dense matches merge instead of repeating text"):
    val dense = one((1 to 50).map(number => s"Line $number mentions Skyros once.").mkString("\n"))
    val found = passages("skyros", body = dense, settings = limits(context = 120, shown = 50, most = 10000))
    assertEquals(found.matches, Passages.Count(50))
    found.shown
      .zip(found.shown.drop(1))
      .foreach((before, after) => assert(before.from.index + before.text.plain.length <= after.from.index))
    assertEquals(found.shown.map(_.spans.size).sum, 50)
    found.shown.foreach(passage =>
      assertEquals(dense.text.sliced(from = passage.from, size = passage.text.length).text, passage.text)
    )

  test("the heading is the chunk's; none before the first heading"):
    assertEquals(first(passages("Preamble")).heading, None)
    assertEquals(first(passages("Theseia")).heading, Some(Body.Heading("Theseus > Cult")))
    assertEquals(first(passages("Güterbock")).heading, Some(Body.Heading("Theseus > Cult")))

  test("a body stored without chunks takes the nearest heading line above the match"):
    val written = one("intro\n\n# Part One\n\nalpha\n\n## Sub ##\n\nbeta")
    assertEquals(first(passages("alpha", body = written)).heading, Some(Body.Heading("Part One")))
    assertEquals(first(passages("beta", body = written)).heading, Some(Body.Heading("Sub")))
    assertEquals(first(passages("intro", body = written)).heading, None)

  test("the passages shown are limited; the total counts them all"):
    val body = Body(
      Vector(
        Body.Chunk(
          Body.Chunk.Ord(0),
          Some(Body.Heading("H")),
          Body.Text.of((1 to 30).map(number => s"Paragraph $number names Skyros.").mkString("\n\n"))
        )
      )
    )
    val found = passages("skyros", body = body, settings = limits(context = 10, shown = 3, most = 10000))
    assertEquals((found.matches, found.total, found.shown.size), (Passages.Count(30), Passages.Count(30), 3))

  test("matches are counted up to the most, then the count says it stopped"):
    val found = search(
      "skyros",
      body = one(Vector.fill(20)("Skyros").mkString(" ")),
      settings = limits(context = 0, shown = 10, most = 5)
    )
    assertEquals(
      found.map(found => (found.matches, found.counting)),
      Right((Passages.Count(5), Passages.Counting.Stopped))
    )

  test("no match or an empty body finds nothing"):
    assertEquals(passages("nowhere").shown, Vector.empty)
    assertEquals(passages("x", body = Body.empty).searched, Body.Length(0))

  test(
    "a caller's limits are clamped to the settings: at least one passage, at most the most; context at most its cap"
  ):
    val settings = limits(context = 600, shown = 10, most = 10000)
    assertEquals(settings.shownOf(None), 10)
    assertEquals(settings.shownOf(Some(Passages.Count(0))), 10)
    assertEquals(settings.shownOf(Some(Passages.Count(500))), 50)
    assertEquals(settings.contextOf(Some(Body.Length(0))), 0)
    assertEquals(settings.contextOf(Some(Body.Length(-1))), 600)
    assertEquals(settings.contextOf(Some(Body.Length(9000))), 3000)
