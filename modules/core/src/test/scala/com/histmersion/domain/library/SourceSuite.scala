package com.histmersion
package domain.library

import com.histmersion.WireEnumValues
import com.histmersion.testsupport.ComparedByValue.given
import com.histmersion.util.json.RawJson
import com.histmersion.util.nonempty.NonEmptyVector
import com.histmersion.util.problem.Problem
import com.histmersion.util.problem.Text.{noun, sentence}
import hearth.kindlings.optics.syntax.*
import io.scalaland.chimney.dsl.*

import com.histmersion.api.{GeoPoint, ListPatch, Write}
import com.histmersion.api.catalogue.{Latitude, Longitude, Period as WirePeriod, Year as WireYear}
import com.histmersion.api.library.{
  AuthorName as WireAuthorName,
  Citekey as WireCitekey,
  Confidence as WireConfidence,
  Doi as WireDoi,
  Edge as WireEdge,
  EdgesPatch,
  Finding as WireFinding,
  FindingsPatch,
  MetadataField,
  MetadataPatch,
  Source as WireSource,
  Title as WireTitle
}
import com.histmersion.domain.ListEdit
import com.histmersion.domain.library.sources.LibraryTransformers.given

class SourceSuite extends munit.FunSuite:

  private val Ck = Citekey("haak2015_massive")
  private val WireCk = WireCitekey("haak2015_massive")
  private val Old = Citekey("old_key")

  private def finding(id: WireFinding.Id, claim: WireFinding.Claim) =
    WireFinding(
      id,
      WireCk,
      claim,
      Some(WireFinding.Region("Anatolia")),
      Some(GeoPoint(Longitude(32.0), Latitude(39.0))),
      Some(WirePeriod(WireYear(-2000), WireYear(-1500))),
      Some(WireFinding.PeriodName("EBA")),
      List(WireFinding.Tags("steppe")),
      Some(WireConfidence.High)
    )

  private val existing = WireSource(
    citekey = WireCk,
    title = WireTitle("Massive migration"),
    authors = List(WireAuthorName("Haak"), WireAuthorName("Reich")),
    doi = Some(WireDoi("10.1038/x")),
    year = Some(WireYear(2015)),
    venue = Some(WireSource.Venue("Nature")),
    status = WireSource.Status.Foundational,
    topics = List(WireSource.Topics("ancient_dna")),
    regions = List(WireSource.Regions("Eurasian Steppe")),
    tags = List(WireSource.Tags("adna"), WireSource.Tags("yamnaya")),
    period = Some(WirePeriod(WireYear(-8000), WireYear(-900))),
    summary = Some(WireSource.Summary("original summary")),
    citedByCount = Some(WireSource.CitedByCount(2038)),
    influentialCitations = None,
    provenance = Some(WireSource.Provenance("unpaywall")),
    calibreId = None,
    ocrMarkdown = Some(WireSource.OcrMarkdown("the whole paper")),
    findings = List(
      finding(WireFinding.Id("haak2015_massive#0"), WireFinding.Claim("first")),
      finding(WireFinding.Id("haak2015_massive#1"), WireFinding.Claim("second"))
    ),
    edges = List(WireEdge(WireCk, WireCitekey("anthony2007_horse"), WireEdge.Kind.References)),
    notes = Some(WireSource.Notes("# article")),
    updatedAt = Some(WireSource.UpdatedAt("2026-08-25T10:00:00.000000Z"))
  )

  private def patched(s: WireSource, p: WireSource.Patch): Either[Source.Refusal, WireSource] =
    s.transformInto[Source].applyPatch(p.transformInto[Source.Patch]).map(_.transformInto[WireSource])

  private def edgesPatched(p: EdgesPatch): Either[Problem, List[WireEdge]] =
    patched(existing, WireSource.Patch(edges = Some(p))).map(_.edges).left.map(_.problem)

  private def put(in: WireSource.Put, aliases: Set[Citekey] = Set.empty): Either[Problem, WireSource] =
    Source.applyPut(Ck, in.transformInto[Source.Put], aliases).map(_.transformInto[WireSource])

  private def decoded(json: String): WireSource.Patch = RawJson.decode[WireSource.Patch](json).toOption.get

  test("the source statuses read back what they write, and no two share a spelling"):
    val w = summon[WireEnumValues[Source.Status]]
    val wires = w.all.toList.map(w.wire)
    assertEquals(wires.distinct, wires, "two values share a wire spelling")
    w.all.foreach(e => assertEquals(w.fromWire(w.wire(e)), Some(e)))
    assertEquals(w.fromWire(WireEnumValues.Wire("no-such-value")), None)
    assertEquals(Source.Status.fromString(Source.Status.Wire("nonsense")), Source.Status.Unassessed)
    assertEquals(Source.Status.Current.wire, "current")
    assertEquals(
      Source.Status.values.toList.map(_.wire),
      List("foundational", "current", "contested", "superseded", "debunked", "retracted", "unassessed")
    )

  test("a tags-only patch leaves findings, body, notes and everything else untouched"):
    val out =
      patched(
        existing,
        WireSource.Patch(tags = Some(ListPatch(add = List(Write.ListItem("sea-peoples")))))
      ).toOption.get
    assertEquals(out.tags, List("adna", "yamnaya", "sea-peoples"))
    assertEquals(out.findings, existing.findings)
    assertEquals(out.ocrMarkdown, existing.ocrMarkdown)
    assertEquals(out.notes, existing.notes)
    assertEquals(out.summary, existing.summary)
    assertEquals(out.edges, existing.edges)
    assertEquals(out.modify(_.tags).setTo(existing.tags), existing)

  test("an empty patch is the identity"):
    assertEquals(patched(existing, WireSource.Patch()), Right(existing))

  test("tags: remove drops, add appends, both dedupe and keep order"):
    val edit =
      ListEdit(add = List(Source.Tags("sea-peoples"), Source.Tags("adna")), remove = List(Source.Tags("yamnaya")))
    assertEquals(edit.applyTo(List(Source.Tags("adna"), Source.Tags("yamnaya"))), List("adna", "sea-peoples"))

  test("tags: replace is the new baseline, then remove and add apply to it"):
    val edit = ListEdit(
      add = List(Source.Tags("c")),
      remove = List(Source.Tags("b")),
      replace = Some(List(Source.Tags("a"), Source.Tags("b")))
    )
    assertEquals(edit.applyTo(List(Source.Tags("adna"), Source.Tags("yamnaya"))), List("a", "c"))

  test("tags: removing something that was also added removes it (remove wins)"):
    assertEquals(
      ListEdit(add = List(Source.Tags("y")), remove = List(Source.Tags("y"))).applyTo(List(Source.Tags("x"))),
      List("x")
    )

  test("findings: two successive adds get two distinct ids"):
    val add = FindingsPatch(add = List(WireFinding.Input(claim = WireFinding.Claim("third"))))
    val once = patched(existing, WireSource.Patch(findings = Some(add))).toOption.get
    val twice = patched(
      once,
      WireSource.Patch(findings =
        Some(FindingsPatch(add = List(WireFinding.Input(claim = WireFinding.Claim("fourth")))))
      )
    ).toOption.get
    assertEquals(once.findings.map(_.id), List("haak2015_massive#0", "haak2015_massive#1", "haak2015_massive#2"))
    assertEquals(
      twice.findings.map(_.id),
      List("haak2015_massive#0", "haak2015_massive#1", "haak2015_massive#2", "haak2015_massive#3")
    )
    assertEquals(twice.findings.map(_.claim), List("first", "second", "third", "fourth"))

  test("findings: an add reuses the lowest FREE id after a removal, never a duplicate"):
    val gapped = patched(
      existing,
      WireSource.Patch(findings = Some(FindingsPatch(remove = List(FindingsPatch.Remove("haak2015_massive#0")))))
    ).toOption.get
    assertEquals(gapped.findings.map(_.id), List("haak2015_massive#1"))
    val refilled = patched(
      gapped,
      WireSource.Patch(findings = Some(FindingsPatch(add = List(WireFinding.Input(WireFinding.Claim("new"))))))
    ).toOption.get
    assertEquals(refilled.findings.map(_.id), List("haak2015_massive#1", "haak2015_massive#0"))
    assertEquals(refilled.findings.map(_.id).distinct.size, 2)

  test("findings: several adds in ONE patch still get distinct ids"):
    val p = FindingsPatch(add =
      List(
        WireFinding.Input(WireFinding.Claim("a")),
        WireFinding.Input(WireFinding.Claim("b")),
        WireFinding.Input(WireFinding.Claim("c"))
      )
    )
    val out = patched(existing, WireSource.Patch(findings = Some(p))).toOption.get
    assertEquals(
      out.findings.map(_.id),
      List("haak2015_massive#0", "haak2015_massive#1", "haak2015_massive#2", "haak2015_massive#3", "haak2015_massive#4")
    )

  test("findings: a confidence outside the vocabulary is refused, never dropped or read as high (#1798)"):
    val bad = FindingsPatch(add =
      List(WireFinding.Input(WireFinding.Claim("x"), confidence = Some(WireConfidence.Wire("certain"))))
    )
    val r = patched(existing, WireSource.Patch(findings = Some(bad)))
    assert(
      r.left.exists(_.problem match
        case Problem.Invalid.Unknown(t, raw, known, _) =>
          t == Problem.TypeName.named[Confidence] && raw == Problem.Raw("certain") &&
          known == Vector(Problem.Raw("high"), Problem.Raw("medium"), Problem.Raw("low"), Problem.Raw("contested"))
        case _ => false),
      r.toString
    )
    val ok = patched(
      existing,
      WireSource.Patch(findings =
        Some(
          FindingsPatch(add =
            List(
              WireFinding.Input(WireFinding.Claim("y"), confidence = Some(WireConfidence.Wire(" Medium "))),
              WireFinding.Input(WireFinding.Claim("z"), confidence = Some(WireConfidence.Wire("")))
            )
          )
        )
      )
    )
    assertEquals(ok.map(_.findings.takeRight(2).map(_.confidence)), Right(List(Some(WireConfidence.Medium), None)))

  test("findings: replace renumbers from 0 and drops the old ones"):
    val p = FindingsPatch(replace = Some(List(WireFinding.Input(WireFinding.Claim("only one")))))
    val out = patched(existing, WireSource.Patch(findings = Some(p))).toOption.get
    assertEquals(out.findings.map(_.id), List("haak2015_massive#0"))
    assertEquals(out.findings.map(_.claim), List("only one"))

  test("findings: remove of an unknown id is a no-op, not an error"):
    val out = patched(
      existing,
      WireSource.Patch(findings = Some(FindingsPatch(remove = List(FindingsPatch.Remove("nope#9")))))
    )
    assertEquals(out.map(_.findings), Right(existing.findings))

  test("findings: geo needs BOTH lon and lat; period needs both bounds"):
    val p = FindingsPatch(add =
      List(
        WireFinding.Input(WireFinding.Claim("half"), lat = Some(Latitude(39.0)), periodStart = None, periodEnd = None)
      )
    )
    val out = patched(existing, WireSource.Patch(findings = Some(p))).toOption.get
    assertEquals(out.findings.last.geo, None)
    assertEquals(out.findings.last.period, None)

  test("findings: a half-specified period is rejected with a readable message"):
    val p = FindingsPatch(add = List(WireFinding.Input(WireFinding.Claim("bad"), periodStart = Some(WireYear(-1000)))))
    val e = patched(existing, WireSource.Patch(findings = Some(p))).swap.toOption.get
    assert(e.problem.sentence.contains("period_start"), e)

  test("metadata: present fields replace, absent fields are left alone"):
    val p = WireSource.Patch(
      metadata = Some(MetadataPatch(status = Some(WireSource.Status.Superseded), year = Some(WireYear(2016)))),
      edges = Some(EdgesPatch(add = List(WireEdge.Input(WireCitekey("newer2020_source"), WireEdge.Kind.SupersededBy))))
    )
    val out = patched(existing, p).toOption.get
    assertEquals(out.status, WireSource.Status.Superseded)
    assertEquals(out.year, Some(WireYear(2016)))
    assertEquals(out.title, existing.title)
    assertEquals(out.authors, existing.authors)
    assertEquals(out.doi, existing.doi)

  test("summary / body / notes / topics / regions each replace only themselves"):
    val out = patched(existing, WireSource.Patch(notes = Some(WireSource.Notes("# rewritten")))).toOption.get
    assertEquals(out.notes, Some("# rewritten"))
    assertEquals(out.summary, existing.summary)
    assertEquals(out.ocrMarkdown, existing.ocrMarkdown)
    assertEquals(out.topics, existing.topics)

  test("period: replaced when present, and an inverted range is rejected"):
    val ok =
      patched(
        existing,
        WireSource.Patch(period = Some(WirePeriod.Input(WireYear(-3300), WireYear(-2600))))
      ).toOption.get
    assertEquals(ok.period, Some(WirePeriod(WireYear(-3300), WireYear(-2600))))
    val inverted = patched(existing, WireSource.Patch(period = Some(WirePeriod.Input(WireYear(-100), WireYear(-900)))))
    assertEquals(inverted.left.map(_.part), Left(Some(Source.Refusal.Part.Period)))

  test("edges: add and remove, always rooted at this citekey, deduped"):
    val p = EdgesPatch(
      add = List(
        WireEdge.Input(WireCitekey("cline2014_1177"), WireEdge.Kind.Supersedes),
        WireEdge.Input(WireCitekey("anthony2007_horse"), WireEdge.Kind.References, Some(WireCk))
      ),
      remove = List(WireEdge.Input(WireCitekey("anthony2007_horse"), WireEdge.Kind.References))
    )
    val out = edgesPatched(p).toOption.get
    assertEquals(out, List(WireEdge(WireCk, WireCitekey("cline2014_1177"), WireEdge.Kind.Supersedes)))
    assert(out.forall(_.src == WireCk))

  test("edges: a src other than the patched citekey is refused, never rewritten into a self-edge"):
    val p = decoded("""{"edges":{"add":[{"src":"kassian2024_rebuttal","dst":"haak2015_massive","kind":"refutes"}]}}""")
    val e = patched(existing, p).swap.toOption.get
    assertEquals(
      e.problem,
      Problem.Invalid.StoredOn(
        Problem.TypeName.named[Edge],
        Problem.Raw("'kassian2024_rebuttal' --refutes--> 'haak2015_massive'"),
        Problem.Raw("kassian2024_rebuttal"),
        Vector(Problem.Field("edges.add"))
      )
    )
    assert(e.problem.sentence.contains("patch 'kassian2024_rebuttal' to record it"), e)
    val rm = EdgesPatch(remove =
      List(WireEdge.Input(WireCitekey("anthony2007_horse"), WireEdge.Kind.References, Some(WireCitekey("other"))))
    )
    assert(edgesPatched(rm).swap.toOption.get.sentence.contains("edges.remove"))

  test("edges: src is optional and defaults to the patched citekey; a self-edge is refused"):
    val p = decoded("""{"edges":{"add":[{"dst":"x2020_y","kind":"challenges"}]}}""")
    assertEquals(
      patched(existing, p).map(_.edges.last),
      Right(WireEdge(WireCk, WireCitekey("x2020_y"), WireEdge.Kind.Challenges))
    )
    assert(edgesPatched(EdgesPatch(add = List(WireEdge.Input(WireCk, WireEdge.Kind.Challenges)))).isLeft)

  test("edges: a src naming the OLD citekey of a renamed source counts as the source itself"):
    val p = WireSource.Patch(edges =
      Some(
        EdgesPatch(add =
          List(WireEdge.Input(WireCitekey("b2020_x"), WireEdge.Kind.Refutes, Some(WireCitekey("old_key"))))
        )
      )
    )
    val fixed = p.transformInto[Source.Patch].followed(Old, Ck)
    assertEquals(
      existing.transformInto[Source].applyPatch(fixed).map(_.edges.last.transformInto[WireEdge]),
      Right(WireEdge(WireCk, WireCitekey("b2020_x"), WireEdge.Kind.Refutes))
    )
    assertEquals(p.transformInto[Source.Patch].followed(Ck, Ck), p.transformInto[Source.Patch])

  test("ifUpdatedAt: matching token passes, stale token fails with an actionable message"):
    val source = existing.transformInto[Source]
    assertEquals(
      source.precondition(WireSource.Patch(ifUpdatedAt = existing.updatedAt).transformInto[Source.Patch]),
      Right(())
    )
    val e = source
      .precondition(
        WireSource
          .Patch(ifUpdatedAt = Some(WireSource.UpdatedAt("2026-01-01T00:00:00.000000Z")))
          .transformInto[Source.Patch]
      )
      .swap
      .toOption
      .get
    assert(e.sentence.contains("has moved on"), e)
    assert(e.sentence.contains("haak2015_massive"), e)

  test("ifUpdatedAt: absent means last-write-wins, and a stale one blocks the whole patch"):
    assert(patched(existing, WireSource.Patch(tags = Some(ListPatch(add = List(Write.ListItem("x")))))).isRight)
    val stale = WireSource.Patch(
      tags = Some(ListPatch(add = List(Write.ListItem("x")))),
      ifUpdatedAt = Some(WireSource.UpdatedAt("nope"))
    )
    assert(patched(existing, stale).isLeft)

  test("put: numbers findings from 0, roots edges at the citekey, defaults status to unassessed"):
    val in = WireSource.Put(
      title = WireTitle("T"),
      findings = List(WireFinding.Input(WireFinding.Claim("a")), WireFinding.Input(WireFinding.Claim("b"))),
      edges = List(
        WireEdge.Input(WireCitekey("x"), WireEdge.Kind.References),
        WireEdge.Input(WireCitekey("y"), WireEdge.Kind.Refutes, Some(WireCk))
      )
    )
    val out = put(in).toOption.get
    assertEquals(out.findings.map(_.id), List("haak2015_massive#0", "haak2015_massive#1"))
    assertEquals(
      out.edges,
      List(
        WireEdge(WireCk, WireCitekey("x"), WireEdge.Kind.References),
        WireEdge(WireCk, WireCitekey("y"), WireEdge.Kind.Refutes)
      )
    )
    assertEquals(out.status, WireSource.Status.Unassessed)

  test("put: a src naming another source is refused, never rewritten"):
    val in = RawJson
      .decode[WireSource.Put](
        """{"title":"T","edges":[{"src":"kassian2024_rebuttal","dst":"x2020_y","kind":"refutes"}]}"""
      )
      .toOption
      .get
    val e = put(in).swap.toOption.get
    assert(
      e match
        case Problem.Invalid.StoredOn(_, _, owner, _) => owner == Problem.Raw("kassian2024_rebuttal")
        case _                                        => false
      ,
      e
    )

  test("put: a self-edge is refused, including one to an old citekey of this source"):
    val self = WireSource.Put(title = WireTitle("T"), edges = List(WireEdge.Input(WireCk, WireEdge.Kind.Challenges)))
    assertEquals(
      put(self).swap.toOption,
      Some(
        Problem.Invalid.Inconsistent(
          NonEmptyVector.of(Problem.Field("src"), Problem.Field("dst")),
          Problem.Invalid.Exclusion.Distinct,
          Vector(Problem.Field("edges"))
        )
      )
    )
    val viaAlias =
      WireSource.Put(
        title = WireTitle("T"),
        edges = List(WireEdge.Input(WireCitekey("old_key"), WireEdge.Kind.Challenges))
      )
    assert(put(viaAlias, Set(Old)).isLeft)

  test("put: a src naming an old citekey of this source is this source"):
    val in = WireSource.Put(
      title = WireTitle("T"),
      edges = List(WireEdge.Input(WireCitekey("b2020_x"), WireEdge.Kind.Refutes, Some(WireCitekey("old_key"))))
    )
    assertEquals(
      put(in, Set(Old)).map(_.edges),
      Right(List(WireEdge(WireCk, WireCitekey("b2020_x"), WireEdge.Kind.Refutes)))
    )
    assert(put(in).isLeft, "without the alias it is another source")

  test("put: Put.of round-trips a source through applyPut"):
    val source = existing.transformInto[Source]
    assertEquals(Source.applyPut(Ck, Source.Put.of(source)), Right(source.modify(_.updatedAt).setTo(None)))

  test("a period bound outside [Earliest, Latest] is a 400, not a stored sentinel"):
    val far =
      WireSource.Put(
        title = WireTitle("T"),
        periodStart = Some(WireYear(-9223372036854775807L)),
        periodEnd = Some(WireYear(-1200))
      )
    val e = put(far).swap.toOption.get
    assert(
      e match
        case Problem.Invalid.OutOfTime(_, _, _, at) => at.lastOption.contains(Problem.Field("period_start"))
        case _                                      => false
      ,
      e
    )
    assertEquals(
      e.sentence,
      "source.period_start: 9223372036854775807 BCE is outside the representable range " +
        "[1000000000 BCE, 1000000000 CE] — deep time is signed YEARS, BCE negative"
    )
    assert(
      put(
        WireSource.Put(
          title = WireTitle("T"),
          periodStart = Some(WireYear(-1200)),
          periodEnd = Some(WireYear(9223372036854775807L))
        )
      ).isLeft
    )

  test("the sentinels themselves are the boundary, and are allowed"):
    assert(
      put(
        WireSource.Put(
          title = WireTitle("T"),
          periodStart = Some(WireYear(-1000000000L)),
          periodEnd = Some(WireYear(1000000000L))
        )
      ).isRight
    )

  test("ordinary deep time still passes"):
    assertEquals(
      put(
        WireSource.Put(title = WireTitle("T"), periodStart = Some(WireYear(-3300)), periodEnd = Some(WireYear(-1200)))
      )
        .map(_.period),
      Right(Some(WirePeriod(WireYear(-3300), WireYear(-1200))))
    )

  test("a finding's period is range-checked too"):
    val in = WireSource.Put(
      title = WireTitle("T"),
      findings = List(
        WireFinding.Input(
          claim = WireFinding.Claim("c"),
          periodStart = Some(WireYear(-1200)),
          periodEnd = Some(WireYear(9223372036854775807L))
        )
      )
    )
    assert(put(in).isLeft)

  test("a blank DOI or venue is stored as none; in a patch, \"\" clears the field"):
    val blank = put(WireSource.Put(WireTitle("T"), doi = Some(WireDoi("  ")), venue = Some(WireSource.Venue(""))))
    assertEquals(blank.map(s => (s.doi, s.venue)), Right((None, None)))
    val stored = blank.toOption.get
      .modify(_.doi)
      .setTo(Some(WireDoi("10.1/x")))
      .modify(_.venue)
      .setTo(Some(WireSource.Venue("V")))
    assertEquals(
      patched(stored, decoded("""{"metadata":{"doi":"","venue":" "}}""")).map(s => (s.doi, s.venue)),
      Right((None, None))
    )
    assertEquals(
      patched(stored, decoded("""{"metadata":{"title":"T2"}}""")).map(s => (s.doi, s.venue)),
      Right((Some(WireDoi("10.1/x")), Some(WireSource.Venue("V"))))
    )

  test("metadata: an explicit null clears a nullable field; absent leaves it alone"):
    val ex = existing.modify(_.calibreId).setTo(Some(WireSource.CalibreId("1805")))
    val p = decoded("""{"metadata":{"doi":null,"venue":null,"year":null,"provenance":null,"calibreId":null}}""")
    val out = patched(ex, p).toOption.get
    assertEquals((out.doi, out.venue, out.year, out.provenance, out.calibreId), (None, None, None, None, None))
    val kept = patched(ex, decoded("""{"metadata":{"title":"T2"}}""")).toOption.get
    assertEquals((kept.doi, kept.year, kept.calibreId), (ex.doi, ex.year, ex.calibreId))

  test("metadata: a field both set and cleared is refused"):
    val p =
      WireSource.Patch(metadata = Some(MetadataPatch(doi = Some(WireDoi("10.1/x")), clear = List(MetadataField.Doi))))
    assertEquals(
      patched(existing, p).swap.toOption.map(_.problem),
      Some(
        Problem.Invalid.Repeated(
          Problem.TypeName.named[Source.Patch.Metadata.Field],
          Problem.Raw("doi"),
          Vector(Problem.Field("metadata"))
        )
      )
    )
    assertEquals(
      Problem.TypeName.named[Source.Patch.Metadata.Field].noun,
      Problem.TypeName.named[MetadataField].noun
    )

  test("metadata: calibreId re-links the source; it must be a Calibre entry number"):
    val p = WireSource.Patch(metadata = Some(MetadataPatch(calibreId = Some(WireSource.CalibreId("1806")))))
    assertEquals(patched(existing, p).map(_.calibreId), Right(Some("1806")))
    val bad = WireSource.Patch(metadata = Some(MetadataPatch(calibreId = Some(WireSource.CalibreId("abc")))))
    assertEquals(
      patched(existing, bad).swap.toOption.map(_.problem),
      Some(
        Problem.Invalid.Unreadable(
          Problem.TypeName.of(Source.CalibreId),
          Problem.Raw("abc"),
          Vector(Problem.Raw("1805")),
          Vector(Problem.Field("metadata"), Problem.Field("calibreId"))
        )
      )
    )
