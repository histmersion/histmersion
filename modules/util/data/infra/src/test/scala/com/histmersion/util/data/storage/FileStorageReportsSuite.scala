package com.histmersion
package util.data.storage

import domain.kernel.grant.Granted
import domain.kernel.principal.Principal
import util.data.registry.{Contribution, Registry}
import util.runtime.Live
import util.storage.{Content, Files, Key, Location, Root}
import util.storage.inspection.{Inspector, Measurement}

import munit.FunSuite

import java.time.{Clock, Instant, ZoneOffset}

final class FileStorageReportsSuite extends FunSuite:
  private val clock = Clock.fixed(Instant.parse("2026-12-18T00:00:00Z"), ZoneOffset.UTC)

  private def store(location: Location, name: Contribution.Store.Name): Contribution.Store = Contribution.Store(
    location,
    name,
    Contribution.Store.Label("label"),
    Contribution.Store.Group("group"),
    None,
    Vector.empty,
    Vector.empty
  )

  private val gazetteer = Contribution.Store.Name("gazetteer")
  private val agents = Contribution.Store.Name("agents")
  private val logs = Contribution.Store.Name("logs")

  private val registry: Registry = Registry
    .from(
      Vector(
        Contribution(
          owner = Contribution.Owner("fixture"),
          stores = Vector(store(Location.GazetteerExtracts, gazetteer), store(Location.AgentHomes, agents))
        )
      )
    )
    .fold(conflict => fail(conflict.toString), identity)

  private def inTemporary[A](work: Root => A): A =
    Files
      .temporary(Location.Scratch)(work(canonical(summon[Files].path(Key.Root))))
      .fold(problems => fail(problems.toString), identity)

  private def canonical(root: Root): Root =
    Files.mount(Location.Scratch, root).fold(problems => fail(problems.toString), _.path(Key.Root))

  private def written(directory: Root, key: Key, text: String): Unit =
    val files = Files.mount(Location.Scratch, directory).fold(problems => fail(problems.toString), identity)
    assertEquals(files.write(key, Content.utf8(text)), Right(()))

  private def read(
      targets: Vector[StorageReports.Target],
      discovery: StorageReports.Discovery,
      entries: Measurement.Entries
  ): StorageReport =
    FileStorageReports(
      registry,
      targets,
      discovery,
      Live.fixed(Measurement.Limits(entries, Measurement.Millis(60000L))),
      clock,
      Inspector.Volumes.fixed(
        Measurement.Volume(
          Measurement.Volume.Id("fixture-disk"),
          Measurement.Bytes(1000000000000L),
          Measurement.Bytes(100000000000L)
        )
      )
    ).read()(using Granted.SettingsRead(Principal.Local))

  test("each uncovered child of the cache directory is its own entry, the rest of the data directory one"):
    inTemporary { base =>
      val data = canonical(base / Key("data"))
      val cache = canonical(base / Key("cache"))
      written(data, Key("logs/a.log"), "1234567")
      written(data, Key("agents/codex/home/state"), "123")
      written(data, Key("notes.txt"), "1234567890")
      written(data, Key("extra/inside"), "12345678901234567890")
      written(cache, Key("gazetteer/extract.ndjson.gz"), "12345678901")
      written(cache, Key("pip/wheel"), "12345")
      val report = read(
        Vector(
          StorageReports.Target(Location.Logs, data / Key("logs"), Some(store(Location.Logs, logs))),
          StorageReports.Target(Location.AgentHomes, data / Key("agents")),
          StorageReports.Target(Location.GazetteerExtracts, cache / Key("gazetteer"))
        ),
        StorageReports.Discovery(caches = Some(cache), data = Some(data)),
        Measurement.Entries(1000L)
      )
      assertEquals(
        report.entries.map(_.store.name),
        Vector(gazetteer, agents, logs, Contribution.Store.Name("cache:pip"), Contribution.Store.Name("data-other"))
      )
      val pip = report.entries(3)
      assertEquals((pip.store.label, pip.root), (Contribution.Store.Label("cache: pip"), cache / Key("pip")))
      assertEquals(pip.measurement.bytes, Measurement.Bytes(5L))
      val other = report.entries(4)
      assertEquals(
        other.gathered,
        Some(StorageReport.Gathered(Vector(Key("extra"), Key("notes.txt")), StorageReport.Gathered.Rest.Complete))
      )
      assertEquals((other.measurement.bytes, other.measurement.files), (Measurement.Bytes(30L), Measurement.Files(2L)))
      assertEquals(other.within, None)
      assertEquals(
        report.volumes,
        Vector(
          Measurement.Volume(
            Measurement.Volume.Id("fixture-disk"),
            Measurement.Bytes(1000000000000L),
            Measurement.Bytes(100000000000L)
          )
        )
      )
      assertEquals(report.entries.map(_.volume), Vector.fill(5)(report.volumes.headOption))
      assertEquals(report.problems, Vector.empty)
    }

  test("a missing cache or data directory discovers nothing and creates nothing"):
    inTemporary { base =>
      val report = read(
        Vector.empty,
        StorageReports.Discovery(caches = Some(base / Key("cache")), data = Some(base / Key("data"))),
        Measurement.Entries(1000L)
      )
      assertEquals((report.entries, report.problems), (Vector.empty, Vector.empty))
      assert(Files.existing(Location.Scratch, base / Key("cache")).isLeft)
      assert(Files.existing(Location.Scratch, base / Key("data")).isLeft)
    }

  test("the data directory is listed within the measurement's entry limit and says it stopped short"):
    inTemporary { base =>
      val data = canonical(base / Key("data"))
      Vector(Key("a"), Key("b"), Key("c"), Key("d")).foreach(key => written(data, key, "1"))
      val report = read(
        Vector.empty,
        StorageReports.Discovery(caches = None, data = Some(data)),
        Measurement.Entries(2L)
      )
      val other = report.entries.headOption.getOrElse(fail("no data-other entry"))
      assertEquals(other.gathered.map(_.rest), Some(StorageReport.Gathered.Rest.Truncated))
      assertEquals(other.gathered.map(_.names.size), Some(2))
    }
