package com.histmersion.domain.library.findings

import com.histmersion.domain.kernel.creator.Creator
import com.histmersion.domain.kernel.entity.Id
import com.histmersion.domain.kernel.geo.{Latitude, LatLon, Longitude}
import com.histmersion.domain.library.{Citekey, LibraryState}
import com.histmersion.domain.library.sources.{Samples, Source}
import com.histmersion.util.identity.Record
import java.time.Instant
import munit.FunSuite

abstract class FindingServiceContract extends FunSuite:
  protected def withService[A](seeded: LibraryState)(use: FindingService => A): A

  private def tell = Samples.tell.citekey
  private def cove = Samples.cove.citekey

  private def at(text: String): Finding.Time = Finding.Time.lift.carried(Samples.Moment.at(text))

  private def walls: Finding = Finding(
    id = Finding.Id("zqalpha1990_tell#2"),
    uid = Id.v7[Record](Instant.parse("2026-12-05T09:10:00Z"), Id.Random(high = 11L, low = 12L)),
    citekey = tell,
    claim = Finding.Claim("The walls of Zqtell fell twice."),
    region = Some(Finding.Region("Anatolia")),
    point = Some(LatLon(Latitude(40.02), Longitude(34.61))),
    period = Samples.lateBronze,
    periodName = Some(Finding.PeriodName("Late Bronze Age")),
    tags = Vector(Finding.Tag("zq-walls"), Finding.Tag("zq-fire")),
    confidence = Some(Finding.Confidence.Contested),
    significance = Some(Finding.Significance.PrimaryTopic),
    creator = Creator.Manual(Creator.Part.Known(Creator.Surface.Cli)),
    created = Some(at("2026-12-01T10:00:00Z")),
    updated = at("2026-12-02T10:00:00Z"),
    origin = Samples.origin
  )

  private def tin: Finding = Finding(
    id = Finding.Id("zqalpha1990_tell#10"),
    uid = Id.v7[Record](Instant.parse("2026-12-05T09:11:00Z"), Id.Random(high = 13L, low = 14L)),
    citekey = tell,
    claim = Finding.Claim("Tin came by sea."),
    region = None,
    point = None,
    period = None,
    periodName = None,
    tags = Vector.empty,
    confidence = None,
    significance = None,
    creator = Creator.Unknown(job = None),
    created = None,
    updated = at("2026-12-03T10:00:00Z"),
    origin = Samples.origin
  )

  private def harbour: Finding = Finding(
    id = Finding.Id("zqbeta2001_cove#1"),
    uid = Id.v7[Record](Instant.parse("2026-12-05T09:12:00Z"), Id.Random(high = 15L, low = 16L)),
    citekey = cove,
    claim = Finding.Claim("A harbour at Zqcove."),
    region = None,
    point = Some(LatLon(Latitude(-12.5), Longitude(-170.25))),
    period = None,
    periodName = None,
    tags = Vector.empty,
    confidence = Some(Finding.Confidence.High),
    significance = Some(Finding.Significance.Mention),
    creator = Creator.Unknown(job = None),
    created = None,
    updated = at("2026-12-03T11:00:00Z"),
    origin = Samples.origin
  )

  protected def library: LibraryState = LibraryState(
    sources = Map(tell -> Samples.tell, cove -> Samples.cove, Samples.bare.citekey -> Samples.bare),
    renamed = Map(Citekey("zqalpha1989_walls") -> tell),
    bodies = Map.empty,
    scans = Map.empty,
    edges = Vector.empty,
    unresolved = Vector.empty,
    findings = Vector(walls, harbour, tin)
  )

  test("a source's findings, by their ids in byte order, read as they were written"):
    withService(library) { findings =>
      assertEquals(findings.ofSource(tell), Right(Vector(tin, walls)))
      assertEquals(findings.ofSource(cove), Right(Vector(harbour)))
    }

  test("a former citekey reads the findings of the source it names now"):
    withService(library) { findings =>
      assertEquals(findings.ofSource(Citekey("zqalpha1989_walls")), Right(Vector(tin, walls)))
    }

  test("a source without findings has none; an unknown citekey is missing"):
    withService(library) { findings =>
      assertEquals(findings.ofSource(Samples.bare.citekey), Right(Vector.empty))
      assertEquals(
        findings.ofSource(Citekey("zqnobody2020_x")).left.map(_.toVector),
        Left(Vector(Source.Problem.Missing(Citekey("zqnobody2020_x"))))
      )
    }
