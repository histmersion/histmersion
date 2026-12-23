package com.histmersion
package domain.library.notes

import domain.kernel.geo.Latitude
import domain.kernel.problem.Problems
import domain.kernel.time.{Period, Year}
import domain.library.Citekey
import domain.library.citations.Edge
import domain.library.findings.Finding
import domain.library.sources.{Body, Import, Source}

import hearth.kindlings.optics.syntax.*
import munit.FunSuite

final class ReadSuite extends FunSuite:
  private def walls: Option[SourceNote.Read.Name] = Some(SourceNote.Read.Name("zqnote2020_walls"))

  private def none: SourceNote.Read.Span = SourceNote.Read.Span(start = None, end = None)

  private def read(
      citekey: Option[SourceNote.Read.Name],
      year: Option[SourceNote.Read.Number] = None,
      period: SourceNote.Read.Span = none,
      findings: Vector[SourceNote.Read.Noted] = Vector.empty,
      supersededBy: Option[Edge.Name] = None,
      relations: Vector[SourceNote.Read.Related] = Vector.empty,
      topics: Vector[Source.Topic] = Vector.empty,
      body: Option[Source.Notes] = None
  ): SourceNote.Read =
    SourceNote.Read(
      citekey = citekey,
      title = None,
      authors = Vector.empty,
      doi = None,
      year = year,
      venue = None,
      provenance = None,
      calibre = None,
      status = None,
      supersededBy = supersededBy,
      relations = relations,
      topics = topics,
      regions = Vector.empty,
      tags = Vector.empty,
      period = period,
      citedBy = None,
      influential = None,
      summary = None,
      findings = findings,
      body = body
    )

  private def noted(
      latitude: Option[SourceNote.Read.Degrees],
      longitude: Option[SourceNote.Read.Degrees]
  ): SourceNote.Read.Noted =
    SourceNote.Read.Noted(
      id = None,
      claim = None,
      region = None,
      latitude = latitude,
      longitude = longitude,
      period = none,
      periodName = None,
      tags = Vector.empty,
      confidence = Some(Finding.Confidence.High),
      significance = None
    )

  private def text: SourceNote.Text = SourceNote.Text("---\nsummary: on [[zqbeta2001_cove]]\n---\nSee [[bronze_age]].")

  private def imported(note: SourceNote.Read, asked: Option[SourceNote.Read.Name]): Either[Problems, Import] =
    note.imported(text = text, asked = asked, scan = None, edited = None)

  test("the front matter's citekey wins over the one asked; the asked one names the source and titles it otherwise"):
    val other = Some(SourceNote.Read.Name("zqother2001_x"))
    val named = imported(read(citekey = walls), other)
    assertEquals(named.map(_.citekey), Right(Citekey("zqnote2020_walls")))
    assertEquals(named.map(_.put.title), Right(Source.Title("zqother2001_x")))
    assertEquals(imported(read(citekey = None), other).map(_.citekey), Right(Citekey("zqother2001_x")))
    assertEquals(
      imported(read(citekey = None), Some(SourceNote.Read.Name("  "))).left.map(_.toVector),
      Left(Vector(SourceNote.Problem.Unnamed))
    )
    assertEquals(
      imported(read(citekey = Some(SourceNote.Read.Name("Not A Key"))), None).left.map(_.toVector),
      Left(Vector(SourceNote.Problem.Malformed(Citekey.typeName)))
    )

  test("a reversed period is turned round; a half period is refused; a year the kernel cannot hold is malformed"):
    val reversed = SourceNote.Read.Span(
      start = Some(SourceNote.Read.Number(-1200L)),
      end = Some(SourceNote.Read.Number(-1500L))
    )
    assertEquals(
      imported(read(citekey = walls, year = Some(SourceNote.Read.Number(2020L)), period = reversed), None)
        .map(found => (found.put.period, found.put.year)),
      Right((Period.from(start = Year(-1500L), end = Year(-1200L)).toOption, Some(Year(2020L))))
    )
    val half = SourceNote.Read.Span(start = Some(SourceNote.Read.Number(-1200L)), end = None)
    assertEquals(
      imported(read(citekey = walls, period = half), None).left.map(_.toVector),
      Left(Vector(SourceNote.Problem.OpenPeriod))
    )
    val until = SourceNote.Read.Span(start = None, end = Some(SourceNote.Read.Number(-1200L)))
    val openFinding = noted(latitude = None, longitude = None).modify(_.period).setTo(until)
    assertEquals(
      imported(read(citekey = walls, findings = Vector(openFinding)), None).left.map(_.toVector),
      Left(Vector(SourceNote.Problem.OpenPeriod))
    )
    assertEquals(imported(read(citekey = walls, period = none), None).map(_.put.period), Right(None))
    assertEquals(
      imported(read(citekey = walls, year = Some(SourceNote.Read.Number(Long.MaxValue))), None).left.map(_.toVector),
      Left(Vector(SourceNote.Problem.Malformed(Year.typeName)))
    )

  test("a finding has a point only with both coordinates; a latitude out of range is malformed"):
    val north = Some(SourceNote.Read.Degrees(39.9))
    val east = Some(SourceNote.Read.Degrees(34.5))
    val both = imported(read(citekey = walls, findings = Vector(noted(north, east))), None)
    assertEquals(both.map(_.put.findings.map(_.point.nonEmpty)), Right(Vector(true)))
    assertEquals(both.map(_.put.findings.map(_.claim)), Right(Vector(Finding.Claim(""))))
    assertEquals(both.map(_.put.findings.map(_.period)), Right(Vector(None)))
    val one = imported(read(citekey = walls, findings = Vector(noted(north, None))), None)
    assertEquals(one.map(_.put.findings.map(_.point)), Right(Vector(None)))
    assertEquals(
      imported(read(citekey = walls, findings = Vector(noted(Some(SourceNote.Read.Degrees(91.0)), east))), None).left
        .map(_.toVector),
      Left(Vector(SourceNote.Problem.Malformed(Latitude.typeName)))
    )

  test("the links of the whole note are its edges, the front matter's included; superseded_by is one too"):
    val found = imported(
      read(
        citekey = walls,
        supersededBy = Some(Edge.Name("zqgamma1975_kings")),
        topics = Vector(Source.Topic("walls"))
      ),
      None
    )
    assertEquals(
      found.map(_.put.edges),
      Right(
        Vector(
          Edge.Input(to = Edge.Name("zqgamma1975_kings"), kind = Edge.Kind.SupersededBy, from = None),
          Edge.Input(to = Edge.Name("zqbeta2001_cove"), kind = Edge.Kind.References, from = None)
        )
      )
    )
    assertEquals(found.map(_.put.topics), Right(Vector(Source.Topic("walls"), Source.Topic("bronze_age"))))

  test("the relations are edges after the links; one repeating a link is kept once; none leaves master's edges"):
    val refutes = SourceNote.Read.Related(Some(Edge.Kind.Refutes), Some(Edge.Name("zqalpha1990_tell")))
    val repeated = SourceNote.Read.Related(Some(Edge.Kind.References), Some(Edge.Name("zqbeta2001_cove")))
    assertEquals(
      imported(read(citekey = walls, relations = Vector(refutes, repeated)), None).map(_.put.edges),
      Right(
        Vector(
          Edge.Input(to = Edge.Name("zqbeta2001_cove"), kind = Edge.Kind.References, from = None),
          Edge.Input(to = Edge.Name("zqalpha1990_tell"), kind = Edge.Kind.Refutes, from = None)
        )
      )
    )
    assertEquals(
      imported(read(citekey = walls), None).map(_.put.edges),
      Right(Vector(Edge.Input(to = Edge.Name("zqbeta2001_cove"), kind = Edge.Kind.References, from = None)))
    )

  test("a relation with no kind the library knows, or naming no source, is refused"):
    val unknown = SourceNote.Read.Related(None, Some(Edge.Name("zqalpha1990_tell")))
    val blank = SourceNote.Read.Related(Some(Edge.Kind.Cites), Some(Edge.Name("  ")))
    val missing = SourceNote.Read.Related(Some(Edge.Kind.Cites), None)
    assertEquals(
      imported(read(citekey = walls, relations = Vector(unknown, blank, missing)), None).left.map(_.toVector),
      Left(Vector(SourceNote.Problem.Unrelated, SourceNote.Problem.Unrelated, SourceNote.Problem.Unrelated))
    )

  test("the body asked for is the scan, the note's body its notes, the edit time carried"):
    val found = read(citekey = walls, body = Some(Source.Notes("A note."))).imported(
      text = text,
      asked = None,
      scan = Some(Body.Text("# Walls")),
      edited = Some(Import.Edited(1L))
    )
    assertEquals(
      found.map(done => (done.put.body, done.put.notes, done.edited)),
      Right((Some(Body.Text("# Walls")), Some(Source.Notes("A note.")), Some(Import.Edited(1L))))
    )

  test("imported OCR normalizes headings, figure names and trailing line breaks"):
    val scan = Body.Text("# Article\n# zqnote2020_walls\n![figure](figures/a%20b.png)\n")
    val result = read(citekey = walls).imported(text, asked = walls, scan = Some(scan), edited = None)
    assertEquals(result.map(_.put.body), Right(Some(Body.Text("![figure](assets/a-b.png)"))))
