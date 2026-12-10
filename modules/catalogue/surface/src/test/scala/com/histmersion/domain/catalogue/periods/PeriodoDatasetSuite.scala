package com.histmersion.domain.catalogue.periods

import com.histmersion.api.catalogue.periods.PeriodsOperations
import com.histmersion.domain.kernel.time.{Period, Year}
import com.histmersion.kernel.boundary.json.NewtypeJson.given
import com.histmersion.kernel.boundary.text.Show.shown
import munit.FunSuite
import sttp.tapir.{Codec, CodecFormat, DecodeResult}

final class PeriodoDatasetSuite extends FunSuite:
  private val bounds: PeriodoDataset.Bounds =
    PeriodoDataset.Bounds(minYear = Year(-3000000L), maxYear = Year(2100L))

  private def body(raw: String): PeriodsOperations.DatasetBody =
    summon[Codec[String, PeriodsOperations.DatasetBody, CodecFormat.TextPlain]].decode(raw) match
      case DecodeResult.Value(found) => found
      case _                         => fail(s"no body in $raw")

  private def parsed(raw: String) =
    PeriodoDataset.parse(body(raw), bounds).fold(problems => fail(problems.toString), identity)

  private def byId(rows: Vector[HistoricalPeriod]): Map[HistoricalPeriod.Id, HistoricalPeriod] =
    rows.map(row => row.id -> row).toMap

  private def spanned(start: Year, end: Year): Period =
    Period.from(start = start, end = end).getOrElse(fail("no period"))

  private val dump =
    """{
      "authorities": {
        "p0aaa": {
          "id": "p0aaa", "type": "Authority",
          "source": {"title": "Archaeological periods of Somewhere", "yearPublished": 2022},
          "periods": {
            "p0aaa01": {"id": "p0aaa01", "label": "Bronze Age", "spatialCoverageDescription": "Greece",
                        "languageTag": "en", "localizedLabels": {"en": ["Age of Bronze", "Bronze Age"]},
                        "start": {"in": {"year": "-3199"}}, "stop": {"in": {"year": "-1049"}}},
            "p0aaa02": {"id": "p0aaa02", "label": "Late Minoan", "broader": "p0aaa01",
                        "spatialCoverageDescription": "Crete",
                        "start": {"in": {"earliestYear": "-1699", "latestYear": "-1674"}},
                        "stop": {"in": {"earliestYear": "-1074", "latestYear": "-1049"}}},
            "p0aaa03": {"id": "p0aaa03", "label": "Late Minoan IA", "broader": "p0aaa02",
                        "start": {"in": {"year": "-1699"}}, "stop": {"in": {"year": "-1624"}}},
            "p0aaa04": {"id": "p0aaa04", "label": "Broken", "start": {"in": {}}, "stop": {"in": {"year": "0100"}}},
            "p0aaa05": {"id": "p0aaa05", "label": "Backwards", "start": {"in": {"year": "0500"}},
                        "stop": {"in": {"year": "0100"}}}
          }
        },
        "p0bbb": {
          "id": "p0bbb", "type": "Authority",
          "source": {"partOf": {"title": "FASTI", "yearPublished": 2004}},
          "periods": {
            "p0bbb01": {"id": "p0bbb01", "label": "Доба ранньої бронзи", "languageTag": "uk",
                        "localizedLabels": {"uk": ["Доба ранньої бронзи"], "en": ["Early Bronze Age"]},
                        "spatialCoverage": [{"id": "http://www.wikidata.org/entity/Q212", "label": "Ukraine"}],
                        "start": {"in": {"year": "-3199"}}, "stop": {"in": {"year": 0}}}
          }
        }
      }
    }"""

  private def withOverlay(overlay: String): String =
    dump.trim.stripSuffix("}") + s""", "histmersion": $overlay}"""

  test("ISO 8601 years count a year 0; signed years do not"):
    assertEquals(PeriodoDataset.isoYear("-2999"), Some(Year(-3000L)))
    assertEquals(PeriodoDataset.isoYear("0000"), Some(Year(-1L)))
    assertEquals(PeriodoDataset.isoYear("0001"), Some(Year(1L)))
    assertEquals(PeriodoDataset.isoYear("0640"), Some(Year(640L)))
    assertEquals(PeriodoDataset.isoYear("-349999"), Some(Year(-350000L)))
    assertEquals(PeriodoDataset.isoYear("about 3000 BC"), None)

  test("a definition's span is its outer bounds, in signed years"):
    val ds = parsed(dump)
    val d = ds.authorities.flatMap(_.periods).map(p => p.id -> p).toMap
    assertEquals(d(HistoricalPeriod.Id("p0aaa01")).period, spanned(Year(-3200L), Year(-1050L)))
    assertEquals(d(HistoricalPeriod.Id("p0aaa02")).period, spanned(Year(-1700L), Year(-1050L)))
    assertEquals(d(HistoricalPeriod.Id("p0bbb01")).period, spanned(Year(-3200L), Year(-1L)))

  test("labels are the authority's own in English, else its English alternative"):
    val d = parsed(dump).authorities.flatMap(_.periods).map(p => p.id -> p).toMap
    assertEquals(d(HistoricalPeriod.Id("p0aaa01")).label, HistoricalPeriod.Label("Bronze Age"))
    assertEquals(d(HistoricalPeriod.Id("p0bbb01")).label, HistoricalPeriod.Label("Early Bronze Age"))

  test("the region is the coverage description, else the coverage labels"):
    val d = parsed(dump).authorities.flatMap(_.periods).map(p => p.id -> p).toMap
    assertEquals(d(HistoricalPeriod.Id("p0bbb01")).region, Some(HistoricalPeriod.Region("Ukraine")))
    assertEquals(d(HistoricalPeriod.Id("p0aaa02")).region, Some(HistoricalPeriod.Region("Crete")))
    assertEquals(d(HistoricalPeriod.Id("p0aaa03")).region, None)

  test("a definition without a readable span is skipped and named, never guessed"):
    val ds = parsed(dump)
    assert(
      !ds.authorities
        .flatMap(_.periods)
        .exists(p => Set(HistoricalPeriod.Id.lifted("p0aaa04"), HistoricalPeriod.Id.lifted("p0aaa05")).contains(p.id))
    )
    assertEquals(ds.skipped.size, 2, ds.skipped.toString)
    assert(
      ds.skipped.exists(s =>
        s.label == HistoricalPeriod.Label("Backwards") && s.reason == SkippedPeriod.Reason.EndsBeforeStart
      ),
      ds.skipped.toString
    )
    assertEquals(
      ds.skipped.find(_.id == HistoricalPeriod.Id("p0aaa04")).map(_.reason),
      Some(SkippedPeriod.Reason.NoSpan)
    )

  test("the authority citation names the PeriodO id, the source and its year"):
    val rows = byId(PeriodoDataset.toPeriods(parsed(dump), Map.empty, roots = false))
    assertEquals(
      rows(HistoricalPeriod.Id("p0aaa01")).authority,
      Some(HistoricalPeriod.Authority("PeriodO p0aaa01 · Archaeological periods of Somewhere (2022)"))
    )
    assertEquals(
      rows(HistoricalPeriod.Id("p0bbb01")).authority,
      Some(HistoricalPeriod.Authority("PeriodO p0bbb01 · FASTI (2004)"))
    )

  test("PeriodO broader links inside the batch are kept; everything else is a root"):
    val rows = byId(PeriodoDataset.toPeriods(parsed(dump), Map.empty, roots = false))
    assertEquals(rows(HistoricalPeriod.Id("p0aaa02")).parentId, Some(HistoricalPeriod.Id("p0aaa01")))
    assertEquals(rows(HistoricalPeriod.Id("p0aaa03")).parentId, Some(HistoricalPeriod.Id("p0aaa02")))
    assertEquals(rows(HistoricalPeriod.Id("p0aaa01")).parentId, None)
    assertEquals(rows(HistoricalPeriod.Id("p0bbb01")).parentId, None)

  test("a broader period outside the batch is dropped, not left dangling"):
    val outside =
      """{"authorities": {"p0aaa": {"id": "p0aaa", "source": {"title": "T"}, "periods": {
        "p0aaa02": {"id": "p0aaa02", "label": "Late", "broader": "p0aaa01",
                    "start": {"in": {"year": "-1699"}}, "stop": {"in": {"year": "-1624"}}}}}}}"""
    val rows = byId(PeriodoDataset.toPeriods(parsed(outside), Map.empty, roots = false))
    assertEquals(rows(HistoricalPeriod.Id("p0aaa02")).parentId, None)

  test("the curated overlay wins over broader"):
    val rows = byId(
      PeriodoDataset.toPeriods(
        parsed(withOverlay("""{"parents": {"p0aaa03": "p0aaa01", "p0bbb01": "p0aaa01"}}""")),
        Map.empty,
        roots = false
      )
    )
    assertEquals(rows(HistoricalPeriod.Id("p0aaa03")).parentId, Some(HistoricalPeriod.Id("p0aaa01")))
    assertEquals(rows(HistoricalPeriod.Id("p0bbb01")).parentId, Some(HistoricalPeriod.Id("p0aaa01")))

  test("with roots, a collection hangs under one node per authority spanning its periods"):
    val rows = PeriodoDataset.toPeriods(parsed(dump), Map.empty, roots = true)
    val m = byId(rows)
    assertEquals(m(HistoricalPeriod.Id("p0aaa")).parentId, None)
    assertEquals(m(HistoricalPeriod.Id("p0aaa")).period, spanned(Year(-3200L), Year(-1050L)))
    assertEquals(m(HistoricalPeriod.Id("p0aaa")).label, HistoricalPeriod.Label("Archaeological periods of Somewhere"))
    assertEquals(m(HistoricalPeriod.Id("p0aaa01")).parentId, Some(HistoricalPeriod.Id("p0aaa")))
    assertEquals(m(HistoricalPeriod.Id("p0aaa02")).parentId, Some(HistoricalPeriod.Id("p0aaa01")))
    assertEquals(m(HistoricalPeriod.Id("p0bbb01")).parentId, Some(HistoricalPeriod.Id("p0bbb")))
    assertEquals(rows.count(_.parentId.isEmpty), 2)

  test("a period already in the store keeps its place — a preset is never buried by a fetch"):
    val existing: Map[HistoricalPeriod.Id, Option[HistoricalPeriod.Id]] = Map(
      HistoricalPeriod.Id("p0aaa01") -> None,
      HistoricalPeriod.Id("p0bbb01") -> Some(HistoricalPeriod.Id("p0aaa01")),
      HistoricalPeriod.Id("p0aaa03") -> Some(HistoricalPeriod.Id("p0aaa01"))
    )
    val m = byId(PeriodoDataset.toPeriods(parsed(dump), existing, roots = true))
    assertEquals(m(HistoricalPeriod.Id("p0aaa01")).parentId, None)
    assertEquals(m(HistoricalPeriod.Id("p0bbb01")).parentId, Some(HistoricalPeriod.Id("p0aaa01")))
    assertEquals(m(HistoricalPeriod.Id("p0aaa03")).parentId, Some(HistoricalPeriod.Id("p0aaa01")))
    assertEquals(m(HistoricalPeriod.Id("p0aaa02")).parentId, Some(HistoricalPeriod.Id("p0aaa01")))

  test("rows come parents first, and a cycle is cut rather than looped"):
    val rows = PeriodoDataset.toPeriods(parsed(dump), Map.empty, roots = true)
    rows.zipWithIndex.foreach { (r, i) =>
      r.parentId.foreach(p => assert(rows.indexWhere(_.id == p) < i, s"${r.id} before its parent $p"))
    }
    val a = HistoricalPeriod(
      HistoricalPeriod.Id("a"),
      HistoricalPeriod.Label("A"),
      None,
      spanned(Year(1L), Year(2L)),
      None,
      Some(HistoricalPeriod.Id("b")),
      preset = None
    )
    val b = HistoricalPeriod(
      HistoricalPeriod.Id("b"),
      HistoricalPeriod.Label("B"),
      None,
      spanned(Year(1L), Year(2L)),
      None,
      Some(HistoricalPeriod.Id("a")),
      preset = None
    )
    val out = PeriodoDataset.parentsFirst(Vector(a, b))
    assertEquals(out.map(_.id).toSet, Set(HistoricalPeriod.Id("a"), HistoricalPeriod.Id("b")))
    assertEquals(out.count(_.parentId.isEmpty), 1)

  test("only() keeps the named authorities; nothing named keeps them all"):
    val ds = parsed(dump)
    assertEquals(
      PeriodoDataset.only(ds, Set(HistoricalPeriod.Id("p0bbb"))).authorities.map(_.id),
      Vector(HistoricalPeriod.Id("p0bbb"))
    )
    assertEquals(PeriodoDataset.only(ds, Set(HistoricalPeriod.Id("p0bbb"))).skipped, Vector.empty)
    assertEquals(PeriodoDataset.only(ds, Set(HistoricalPeriod.Id("p0aaa"))).skipped.size, 2)
    assertEquals(PeriodoDataset.only(ds, Set.empty).authorities.size, 2)

  private def authorityOf(periods: String): String =
    s"""{"authorities": {"p0eam": {"id": "p0eam", "source": {"title": "EAMENA"}, "periods": {$periods}}}}"""

  private def defn(id: String, label: String, start: String, stop: String, extra: String): String =
    s""""$id": {"id": "$id", "label": "$label", "spatialCoverageDescription": "Egypt",
       "start": {"in": {"year": "$start"}}, "stop": {"in": {"year": "$stop"}}$extra}"""

  test("a definition outside -3,000,000..2100 is skipped and reported, never clamped"):
    val ds = parsed(
      authorityOf(
        List(
          defn(id = "p0eam01", label = "Old Kingdom", start = "-2700", stop = "2150", extra = ""),
          defn(id = "p0eam02", label = "Too early", start = "-3500000", stop = "-3000000", extra = ""),
          defn(id = "p0eam03", label = "Middle Kingdom", start = "-2054", stop = "-1649", extra = "")
        ).mkString(",")
      )
    )
    assertEquals(ds.authorities.flatMap(_.periods).map(_.id), Vector(HistoricalPeriod.Id("p0eam03")))
    assertEquals(
      ds.skipped.map(s => s.id -> s.reason),
      Vector(
        HistoricalPeriod.Id("p0eam01") -> SkippedPeriod.Reason.OutOfRange,
        HistoricalPeriod.Id("p0eam02") -> SkippedPeriod.Reason.OutOfRange
      )
    )
    assert(ds.skipped.head.detail.shown.contains("2150"), ds.skipped.head.detail.shown)

  test("a definition far longer than every other its authority gives for the region is skipped"):
    val phases = (1 to 4).map(i =>
      defn(
        id = s"p0eam1$i",
        label = s"Phase $i",
        start = s"${-3000 + i * 300}",
        stop = s"${-2800 + i * 300}",
        extra = ""
      )
    )
    val ds = parsed(
      authorityOf(
        (phases :+ defn(id = "p0eam20", label = "Old Kingdom", start = "-2700", stop = "1950", extra = ""))
          .mkString(",")
      )
    )
    assertEquals(
      ds.skipped.map(s => s.id -> s.reason),
      Vector(HistoricalPeriod.Id("p0eam20") -> SkippedPeriod.Reason.ImplausibleSpan)
    )
    assertEquals(ds.authorities.flatMap(_.periods).size, 4)

  test("an umbrella (another definition's broader) and a sparse region are never judged implausible"):
    val phases = (1 to 4).map(i =>
      defn(
        id = s"p0eam1$i",
        label = s"Phase $i",
        start = s"${-3000 + i * 300}",
        stop = s"${-2800 + i * 300}",
        extra = """, "broader": "p0eam20""""
      )
    )
    val umbrella = parsed(
      authorityOf(
        (phases :+ defn(id = "p0eam20", label = "Pharaonic", start = "-3100", stop = "1950", extra = "")).mkString(",")
      )
    )
    assertEquals(umbrella.skipped, Vector.empty)
    val sparse = parsed(
      authorityOf(
        List(
          defn(id = "p0eam01", label = "Short", start = "-1000", stop = "-900", extra = ""),
          defn(id = "p0eam02", label = "Long", start = "-3000", stop = "1900", extra = "")
        ).mkString(",")
      )
    )
    assertEquals(sparse.skipped, Vector.empty)

  test("what is not a PeriodO dataset is refused"):
    assert(PeriodoDataset.parse(body("""{"type": "FeatureCollection"}"""), bounds).isLeft)
    assert(PeriodoDataset.parse(body("not json"), bounds).isLeft)

  test("a seed's presets and version are read; an unknown region heading is refused"):
    val d = parsed(withOverlay("""{"version": 3, "presets": {"p0aaa01": "aegean", "p0bbb01": "eastern-europe"}}"""))
    assertEquals(d.version, Some(PeriodoDataset.Version.lifted(3)))
    assertEquals(
      d.presets,
      Map(
        PeriodoDataset.PresetsKey.lifted("p0aaa01") -> PresetRegion.Aegean,
        PeriodoDataset.PresetsKey.lifted("p0bbb01") -> PresetRegion.EasternEurope
      )
    )
    assert(PeriodoDataset.curated(d))
    val rows = byId(PeriodoDataset.toPeriods(d, Map.empty, roots = false))
    assertEquals(rows(HistoricalPeriod.Id("p0aaa01")).preset, Some(PresetRegion.Aegean))
    assertEquals(rows(HistoricalPeriod.Id("p0aaa02")).preset, None)
    val bad = PeriodoDataset.parse(body(withOverlay("""{"presets": {"p0aaa01": "atlantis"}}""")), bounds)
    assert(
      bad.left.toOption.exists(_.toVector.exists {
        case HistoricalPeriod.Problem.UnknownPreset(_) => true
        case _                                         => false
      }),
      bad.toString
    )
    assert(!PeriodoDataset.curated(parsed(dump)))

  test("a curated seed re-files its own rows; a raw dump keeps where the store has them"):
    val existing: Map[HistoricalPeriod.Id, Option[HistoricalPeriod.Id]] = Map(
      HistoricalPeriod.Id("p0aaa01") -> Some(HistoricalPeriod.Id("p0zzz01")),
      HistoricalPeriod.Id("p0aaa02") -> Some(HistoricalPeriod.Id("p0zzz01"))
    )
    val seeded = byId(
      PeriodoDataset.toPeriods(
        parsed(withOverlay("""{"presets": {"p0aaa01": "aegean"}}""")),
        existing,
        roots = false
      )
    )
    assertEquals(seeded(HistoricalPeriod.Id("p0aaa01")).parentId, None)
    assertEquals(seeded(HistoricalPeriod.Id("p0aaa02")).parentId, Some(HistoricalPeriod.Id("p0aaa01")))
    val fetched = byId(PeriodoDataset.toPeriods(parsed(dump), existing, roots = false))
    assertEquals(fetched(HistoricalPeriod.Id("p0aaa01")).parentId, Some(HistoricalPeriod.Id("p0zzz01")))
