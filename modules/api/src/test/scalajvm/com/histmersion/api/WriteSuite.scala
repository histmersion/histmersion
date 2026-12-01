package com.histmersion
package api

import com.histmersion.api.automation.queue.QueuePatch
import com.histmersion.util.json.RawJson.*
import com.histmersion.util.json.RawJson

import com.histmersion.util.problem.{Problem, Problems}
import sttp.model.StatusCode
import com.histmersion.testsupport.ComparedByValue.given

import com.histmersion.api.library.Confidence
import com.histmersion.api.catalogue.{EventPatch, Period}
import com.histmersion.api.library.{Edge, EdgesPatch, Finding, FindingsPatch, MetadataField, MetadataPatch, Source}
import com.histmersion.api.automation.Goal
import com.histmersion.api.catalogue.Attestation
import com.histmersion.api.research.Article
import com.histmersion.api.library.Citekey
import com.histmersion.api.catalogue.Longitude
import com.histmersion.api.catalogue.Latitude
import com.histmersion.api.catalogue.Year
import com.histmersion.api.library.Title
import com.histmersion.api.library.AuthorName
import com.histmersion.api.library.Doi
import com.histmersion.lint.{tolerated, LintRule}

/** The write inputs on the wire: what decodes, what is refused when decoded, what the encoders write. How a put or a
  * patch is applied is the domain's (`domain.library.SourceSuite`).
  */
@tolerated(LintRule.G44, "pending G44 (raw value only in the newtype's companion or at a lifted boundary)")
class WriteSuite extends munit.FunSuite:

  private val ck = "haak2015_massive"

  @tolerated(LintRule.G44, "pending G44 (raw value only in the newtype's companion or at a lifted boundary)")
  private def finding(n: Finding.Ordinal, claim: Finding.Claim) =
    Finding(
      Finding.Id(s"$ck#$n"),
      Citekey(ck),
      claim,
      Some(Finding.Region("Anatolia")),
      Some(GeoPoint(Longitude(32.0), Latitude(39.0))),
      Some(Period(Year(-2000), Year(-1500))),
      Some(Finding.PeriodName("EBA")),
      List(Finding.Tags("steppe")),
      Some(Confidence.High)
    )

  @tolerated(LintRule.G44, "pending G44 (raw value only in the newtype's companion or at a lifted boundary)")
  private val existing = Source(
    citekey = Citekey(ck),
    title = Title("Massive migration"),
    authors = (List("Haak", "Reich")).map(AuthorName.apply),
    doi = (Some("10.1038/x")).map(Doi.apply),
    year = (Some(2015)).map(Year.apply),
    venue = (Some("Nature")).map(Source.Venue.apply),
    status = Source.Status.Foundational,
    topics = List(Source.Topics("ancient_dna")),
    regions = List(Source.Regions("Eurasian Steppe")),
    tags = List(Source.Tags("adna"), Source.Tags("yamnaya")),
    period = Some(Period(Year(-8000), Year(-900))),
    summary = Some(Source.Summary("original summary")),
    citedByCount = Some(Source.CitedByCount(2038)),
    influentialCitations = None,
    provenance = Some(Source.Provenance("unpaywall")),
    calibreId = None,
    ocrMarkdown = Some(Source.OcrMarkdown("the whole paper")),
    findings =
      List(finding(Finding.Ordinal(0), Finding.Claim("first")), finding(Finding.Ordinal(1), Finding.Claim("second"))),
    edges = List(Edge(Citekey(ck), Citekey("anthony2007_horse"), Edge.Kind.References)),
    notes = Some(Source.Notes("# article")),
    updatedAt = Some(Source.UpdatedAt("2026-08-25T10:00:00.000000Z"))
  )

  test("edges: an unknown kind is refused when the patch is decoded"):
    assert(RawJson.decode[Source.Patch]("""{"edges":{"add":[{"dst":"a","kind":"disagrees"}]}}""").isLeft)

  // #395: status was a free String — an unknown value silently became "unassessed"
  test("a status in a write must be one the store knows; the wire spelling round-trips"):
    import com.histmersion.util.json.RawJson.*
    assertEquals(
      RawJson.decode[Source.Patch]("""{"metadata":{"status":"superseded"}}""").map(_.metadata.flatMap(_.status)),
      Right(Some(Source.Status.Superseded))
    )
    assert(RawJson.decode[Source.Patch]("""{"metadata":{"status":"supersceded"}}""").isLeft, "a misspelling is refused")
    assert(RawJson.decode[Source.Put]("""{"title":"T","status":"bogus"}""").isLeft)
    assertEquals(
      Source
        .Put(Title("T"), status = Some(Source.Status.Contested))
        .asJson
        .noSpaces
        .contains("\"status\":\"contested\""),
      true
    )

  test("metadata: an explicit null decodes as a clear of that field"):
    val p = RawJson
      .decode[Source.Patch](
        """{"metadata":{"doi":null,"venue":null,"year":null,"provenance":null,"calibreId":null}}"""
      )
      .toOption
      .get
    assertEquals(p.metadata.map(_.clear.toSet), Some(MetadataField.values.toSet))

  test("metadata: null on a field that cannot be cleared is refused, not ignored"):
    val e = RawJson.decode[Source.Patch]("""{"metadata":{"title":null}}""").swap.toOption.get
    assert(e.contains("metadata.title cannot be cleared"), e)

  test("metadata: the encoder omits absent fields, so a round trip never turns absent into a clear"):
    import com.histmersion.util.json.RawJson.*
    val m = MetadataPatch(title = (Some("T")).map(Title.apply), clear = List(MetadataField.Doi))
    val json = Source.Patch(metadata = Some(m)).asJson.noSpaces
    assert(!json.contains("\"venue\""), json)
    assertEquals(RawJson.decode[Source.Patch](json).map(_.metadata), Right(Some(m)))

  // ── #813: an unknown or misplaced key is refused, naming the key and the expected shape ─────────
  test("strict: an unknown top-level key in a patch is refused, with the keys that are accepted"):
    val e = RawJson.decode[Source.Patch]("""{"tagz":{"add":["x"]},"summary":"s"}""").swap.toOption.get
    assert(e.contains("unknown key 'tagz' (one of: metadata, summary, body, notes"), e)

  test("strict: a key that belongs in a nested part says where it goes"):
    val e = RawJson.decode[Source.Patch]("""{"status":"current","title":"T"}""").swap.toOption.get
    assert(e.contains("unknown key 'status' (one of: metadata, "), e)
    assert(e.contains("unknown key 'title' (one of: metadata, "), e)
    assert(e.contains("'status' belongs under 'metadata' (metadata.status)"), e)
    assert(e.contains("'title' belongs under 'metadata' (metadata.title)"), e)

  test("strict: nested parts are strict too, and the message carries the path"):
    val tags = RawJson.decode[Source.Patch]("""{"tags":{"items":["x"]}}""").swap.toOption.get
    assert(tags.contains("tags: unknown key 'items' (one of: add, remove, replace)"), tags)
    val f = RawJson.decode[Source.Patch]("""{"findings":{"add":[{"claim":"c","date":-1200}]}}""").swap.toOption.get
    assert(f.contains("unknown key 'date'"), f)
    assert(f.contains("findings.add"), f)
    val meta = RawJson.decode[Source.Patch]("""{"metadata":{"stauts":"current"}}""").swap.toOption.get
    assert(meta.contains("metadata: unknown key 'stauts'"), meta)

  test("strict: an array where an object is expected names the expected shape"):
    val e = RawJson.decode[Source.Patch]("""{"tags":["a","b"]}""").swap.toOption.get
    assert(e.contains("tags: expected an object with keys add, remove, replace; got an array"), e)

  test("strict: put, articles and the other write inputs refuse unknown keys"):
    assert(RawJson.decode[Source.Put]("""{"title":"T","citekey":"x"}""").isLeft)
    assert(RawJson.decode[Source.Put]("""{"title":"T","edges":[{"dst":"a","kind":"refutes","weight":1}]}""").isLeft)
    assert(RawJson.decode[Article.Patch]("""{"appendix":"x"}""").isLeft)
    assert(
      RawJson.decode[Article.Put]("""{"title":"T","kind":"concept","body":"b","period":{"start":1,"end":2}}""").isLeft
    )
    assert(RawJson.decode[Goal.Patch]("""{"state":"done"}""").isLeft)
    assert(RawJson.decode[EventPatch]("""{"name":"x"}""").isLeft)
    assert(RawJson.decode[Attestation.Patch]("""{"quoted":"x"}""").isLeft)
    assert(RawJson.decode[QueuePatch]("""{"done":true}""").isLeft)

  test("strict: what the encoders write decodes again (the CLI and the web UI never send a refused key)"):
    import com.histmersion.util.json.RawJson.*
    val p = Source.Patch(
      metadata = Some(MetadataPatch(title = (Some("T")).map(Title.apply), clear = List(MetadataField.Doi))),
      summary = Some(Source.Summary("s")),
      tags = Some(ListPatch(add = List(Write.ListItem("a")), replace = Some(List(Write.ListItem("b"))))),
      findings = Some(
        FindingsPatch(add =
          List(Finding.Input(Finding.Claim("c"), lat = Some(Latitude(1.0)), lon = Some(Longitude(2.0))))
        )
      ),
      edges = Some(EdgesPatch(add = List(Edge.Input(Citekey("d"), Edge.Kind.Refutes)))),
      period = Some(Period.Input(Year(-10), Year(10))),
      ifUpdatedAt = Some(Source.UpdatedAt("t"))
    )
    assertEquals(RawJson.decode[Source.Patch](p.asJson.noSpaces), Right(p))
    val put = Source.Put.of(existing)
    assertEquals(RawJson.decode[Source.Put](put.asJson.noSpaces), Right(put))
    val ap =
      Article.Patch(
        append = Some(Article.Patch.Append("x")),
        tags = Some(ListPatch(add = List(Write.ListItem("t")))),
        period = Some(Period.Input(Year(1), Year(2)))
      )
    assertEquals(RawJson.decode[Article.Patch](ap.asJson.noSpaces), Right(ap))

  test("strict: metadata null-clears still work alongside the key check"):
    assertEquals(
      RawJson.decode[Source.Patch]("""{"metadata":{"doi":null}}""").map(_.metadata.map(_.clear)),
      Right(Some(List(MetadataField.Doi)))
    )
    assert(
      RawJson.decode[Source.Patch]("""{"metadata":{"isbn":null}}""").swap.toOption.get.contains("unknown key 'isbn'")
    )

  test("an error answers with its first problem's status; a code a site still gives keeps its own until step 7"):
    val (key, stamp) = (Problem.Raw("x"), Problem.Conflict.Stamp("2026-11-01T10:00:00Z"))
    val title = Problem.Invalid.Missing.here(Problem.Field("title"))
    val missing = Problem.NotFound.Entity(Problem.TypeName.of(Citekey), key)
    val stale = Problem.Conflict.Stale(Problem.TypeName.of(Citekey), key, stamp, stamp)
    val (invalid, notFound) = (Some(Api.Error.Code(Write.CodeInvalid)), Some(Api.Error.Code(Write.CodeNotFound)))
    assertEquals(Api.Error(missing, invalid).status, StatusCode.NotFound)
    assertEquals(Api.Error(title).status, StatusCode.BadRequest)
    assertEquals(Api.Error(title, notFound).status, StatusCode.NotFound)
    assertEquals(Api.Error(title, invalid).status, StatusCode.BadRequest)
    assertEquals(Api.Error(Problems.of(stale, missing)).status, StatusCode.PreconditionFailed)
    val two = Api.Error(Problems.of(title, missing), None)
    assertEquals(two.problems.size, 2)
    val json = two.asJson.noSpaces
    assert(json.startsWith("""{"problems":[{"""), json)
    assertEquals(RawJson.decode[Api.Error](json), Right(two))
