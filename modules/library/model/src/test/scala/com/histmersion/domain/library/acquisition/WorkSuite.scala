package com.histmersion
package domain.library.acquisition

import domain.kernel.time.Year
import domain.library.Citekey

import hearth.kindlings.optics.syntax.*
import munit.FunSuite

final class WorkSuite extends FunSuite:
  test("candidate metadata fills missing fields, keeps its first values and preserves open access"):
    val doi = Work.Doi("10.5555/candidate")
    val first = Work.empty(doi).modify(_.title).setTo(Some(Work.Title("First title")))
    val next = Work
      .empty(doi)
      .modify(_.title)
      .setTo(Some(Work.Title("Other title")))
      .modify(_.authors)
      .setTo(Vector(Work.Author("Fixture Author")))
      .modify(_.summary)
      .setTo(Some(Work.Abstract("A synthetic abstract")))
      .modify(_.access)
      .setTo(Work.Access.Open)
    val merged = Work.richer(first = first, next = next)
    assertEquals(merged.title, first.title)
    assertEquals(merged.authors, next.authors)
    assertEquals(merged.summary, next.summary)
    assertEquals(merged.access, Work.Access.Open)
    assertEquals(merged.candidateDoi, Some(doi))
    val preprint = first.modify(_.doi).setTo(None).modify(_.arxiv).setTo(Some(Work.ArxivId("2401.12345")))
    assertEquals(preprint.candidateDoi, Some(Work.Doi("10.48550/arxiv.2401.12345")))
    assertEquals(
      Candidate.Abstract.shortened(Work.Abstract("abcdef"), Candidate.Abstract.Chars(3)),
      Candidate.Abstract("abc")
    )
  private def titled(authors: Vector[Work.Author], year: Option[Year], title: Option[Work.Title]): Work =
    Work
      .empty(Work.Doi("10.5555/zq.any"))
      .modify(_.authors)
      .setTo(authors)
      .modify(_.year)
      .setTo(year)
      .modify(_.title)
      .setTo(title)

  test("a DOI is found bare, behind doi: or a resolver, lower-cased and without a sentence's punctuation"):
    assertEquals(Work.Doi.parsed(Work.Written("10.5555/ZQ.Open")), Some(Work.Doi("10.5555/zq.open")))
    assertEquals(Work.Doi.parsed(Work.Written("https://doi.org/10.5555/ZQ.CITED")), Some(Work.Doi("10.5555/zq.cited")))
    assertEquals(Work.Doi.parsed(Work.Written("doi: 10.5555/zq.x).")), Some(Work.Doi("10.5555/zq.x")))
    assertEquals(Work.Doi.parsed(Work.Written("zqa_cited")), None)

  test("an arXiv id, new or old style, and the DOI arXiv gives it"):
    assertEquals(Work.ArxivId.parsed(Work.Written("arxiv:2101.00001v2")), Some(Work.ArxivId("2101.00001")))
    assertEquals(Work.ArxivId.parsed(Work.Written("hep-th/9901001")), Some(Work.ArxivId("hep-th/9901001")))
    assertEquals(Work.ArxivId("2101.00001").doi, Work.Doi("10.48550/arxiv.2101.00001"))
    assertEquals(
      Work.ArxivId.landing(Work.Url("https://arxiv.org/pdf/2101.00001.pdf")),
      Some(Work.ArxivId("2101.00001"))
    )

  test("the proposed citekey is the first author's surname, the year and the first long word, folded"):
    val roads = titled(
      Vector(Work.Author("Ann Zqauthor"), Work.Author("Bo Zqwriter")),
      Some(Year(2019L)),
      Some(Work.Title("Tin roads of Zqland"))
    )
    assertEquals(roads.proposed, Some(Citekey("zqauthor2019_roads")))
    val accented = titled(Vector(Work.Author("Güterbock, Hans")), Some(Year(1938L)), Some(Work.Title("Études")))
    assertEquals(accented.candidates, Vector(Citekey("guterbock1938_etudes"), Citekey("gterbock1938_tudes")))
    assertEquals(titled(Vector.empty, Some(Year(101L)), None).proposed, Some(Citekey("anonnd")))

  test("a found work is held by its DOI first, else by a citekey the corpus has"):
    val roads = titled(Vector(Work.Author("Ann Zqauthor")), Some(Year(2019L)), Some(Work.Title("Tin roads")))
    assertEquals(
      Work.Found.marked(roads, Map(Work.Doi("10.5555/zq.any") -> Citekey("zqa_held")), Set.empty).citekey,
      Some(Citekey("zqa_held"))
    )
    assertEquals(
      Work.Found.marked(roads, Map.empty, Set(Citekey("zqauthor2019_roads"))).held,
      Some(Citekey("zqauthor2019_roads"))
    )
    assertEquals(Work.Found.marked(roads, Map.empty, Set.empty).held, None)
    assertEquals(Work.Found.marked(roads, Map.empty, Set.empty).citekey, Some(Citekey("zqauthor2019_roads")))

  test("an inverted abstract is read back in its words' order"):
    assertEquals(
      Work.Abstract.inverted(Vector(Work.Written("abstract.") -> 1, Work.Written("Zq") -> 0)),
      Some(Work.Abstract("Zq abstract."))
    )
    assertEquals(Work.Abstract.inverted(Vector.empty), None)
