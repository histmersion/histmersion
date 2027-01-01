package com.histmersion
package server.data

import server.{DataComposition, GazetteerMounts}
import util.data.registry.Contribution
import util.data.storage.StorageReports
import util.storage.{Location, Root}

import hearth.kindlings.optics.syntax.*
import munit.FunSuite

final class InstalledStoresSuite extends FunSuite:
  private def placed(targets: Vector[StorageReports.Target]): Vector[(Location, Root)] =
    targets.map(target => target.location -> target.root)

  test("a bundled install measures its cluster, binaries, converter and kit beside the data directory's stores"):
    val roots = InstalledStores.Roots(
      data = Root("/data"),
      bundle = Some(Root("/opt/histmersion")),
      agents = Root(""),
      codex = Root("")
    )
    assertEquals(
      placed(InstalledStores.targets(roots)),
      Vector(
        Location.DatabaseCluster -> Root("/data/pg"),
        Location.Install -> Root("/opt/histmersion"),
        Location.Converter -> Root("/opt/histmersion/converter"),
        Location.RelinkKit -> Root("/opt/histmersion/kit"),
        Location.Toolchain -> Root("/data/toolchain"),
        Location.Plugins -> Root("/data/plugins"),
        Location.AgentHomes -> Root("/data/agents"),
        Location.CodexSessions -> Root("/data/agents/codex/home")
      )
    )

  test("the served stores keep master's order and measure the whole logs directory, corpus only when set"):
    val roots = InstalledStores.Roots(data = Root("/data"), bundle = None, agents = Root(""), codex = Root(""))
    val stores = InstalledStores.Served(
      backups = Root("/b"),
      originals = Root("/o"),
      spool = Root("/s"),
      bundles = Root("/x"),
      basemap = Root("/m"),
      logs = Root("/data/logs"),
      corpus = None,
      roots = roots,
      gazetteer = Vector(StorageReports.Target(Location.GazetteerFolder, Root("/data/gazetteer")))
    )
    assertEquals(
      placed(InstalledStores.served(stores)),
      Vector(
        Location.Backups -> Root("/b"),
        Location.IngestOriginals -> Root("/o"),
        Location.Spool -> Root("/s"),
        Location.Bundles -> Root("/x"),
        Location.Basemap -> Root("/m"),
        Location.Logs -> Root("/data/logs")
      ) ++ placed(InstalledStores.targets(roots)) :+ (Location.GazetteerFolder -> Root("/data/gazetteer"))
    )
    assertEquals(
      placed(InstalledStores.served(stores.modify(_.corpus).setTo(Some(Root("/corpus"))))).lift(6),
      Some(Location.CorpusFolder -> Root("/corpus"))
    )

  test("without a bundle no cluster or install is shown, and configured agent and Codex homes win"):
    val roots = InstalledStores.Roots(
      data = Root("/data"),
      bundle = None,
      agents = Root("/agents"),
      codex = Root("/codex")
    )
    assertEquals(
      placed(InstalledStores.targets(roots)),
      Vector(
        Location.Toolchain -> Root("/data/toolchain"),
        Location.Plugins -> Root("/data/plugins"),
        Location.AgentHomes -> Root("/agents"),
        Location.CodexSessions -> Root("/codex")
      )
    )

  test("every installed or registered location resolves to a shown store with master's key"):
    val roots =
      InstalledStores.Roots(data = Root("/data"), bundle = Some(Root("/opt")), agents = Root(""), codex = Root(""))
    val names = InstalledStores.targets(roots).flatMap(_.store(DataComposition.dataRegistry)).map(_.name)
    assertEquals(
      names,
      Vector(
        Contribution.Store.Name("database-cluster"),
        Contribution.Store.Name("install"),
        Contribution.Store.Name("converter"),
        Contribution.Store.Name("relink-kit"),
        Contribution.Store.Name("toolchain"),
        Contribution.Store.Name("plugins"),
        Contribution.Store.Name("agents"),
        Contribution.Store.Name("codex-home")
      )
    )

  test("the gazetteer folder is shown only where it is not the extracts' folder"):
    val apart = GazetteerMounts.Roots(
      extracts = Root("/cache/gazetteer"),
      drop = Root("/data/gazetteer/lpf"),
      seed = Root("/seed")
    )
    assertEquals(
      placed(apart.targets(Root("/data"))),
      Vector(
        Location.GazetteerExtracts -> Root("/cache/gazetteer"),
        Location.GazetteerFolder -> Root("/data/gazetteer"),
        Location.GazetteerDrop -> Root("/data/gazetteer/lpf")
      )
    )
    val same = GazetteerMounts.Roots(
      extracts = Root("/data/gazetteer"),
      drop = Root("/data/gazetteer/lpf"),
      seed = Root("/seed")
    )
    assertEquals(
      placed(same.targets(Root("/data"))).map(_._1),
      Vector(Location.GazetteerExtracts, Location.GazetteerDrop)
    )
