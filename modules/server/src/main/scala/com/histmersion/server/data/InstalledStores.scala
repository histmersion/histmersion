package com.histmersion
package server.data

import util.data.registry.Contribution
import util.data.storage.StorageReports
import util.storage.{Key, Location, Root}

object InstalledStores:
  def logs: Contribution.Store = installed(
    Location.Logs,
    Contribution.Store.Name("logs"),
    Contribution.Store.Label("logs"),
    Contribution.Store.Group("logs")
  )

  def toolchain: Contribution.Store = installed(
    Location.Toolchain,
    Contribution.Store.Name("toolchain"),
    Contribution.Store.Label("GraalVM toolchain"),
    Contribution.Store.Group("install")
  )

  def plugins: Contribution.Store = installed(
    Location.Plugins,
    Contribution.Store.Name("plugins"),
    Contribution.Store.Label("plugins"),
    Contribution.Store.Group("install")
  )

  def install: Contribution.Store = installed(
    Location.Install,
    Contribution.Store.Name("install"),
    Contribution.Store.Label("install (binaries, Postgres, converter)"),
    Contribution.Store.Group("install")
  )

  def converter: Contribution.Store = installed(
    Location.Converter,
    Contribution.Store.Name("converter"),
    Contribution.Store.Label("OCR converter (Python, models)"),
    Contribution.Store.Group("install")
  )

  def relinkKit: Contribution.Store = installed(
    Location.RelinkKit,
    Contribution.Store.Name("relink-kit"),
    Contribution.Store.Label("plugin relink kit"),
    Contribution.Store.Group("install")
  )

  final case class Roots(data: Root, bundle: Option[Root], agents: Root, codex: Root) derives CanEqual

  final case class Served(
      backups: Root,
      originals: Root,
      spool: Root,
      bundles: Root,
      basemap: Root,
      logs: Root,
      corpus: Option[Root],
      roots: Roots,
      gazetteer: Vector[StorageReports.Target]
  )

  def served(stores: Served): Vector[StorageReports.Target] =
    Vector(
      StorageReports.Target(Location.Backups, stores.backups),
      StorageReports.Target(Location.IngestOriginals, stores.originals),
      StorageReports.Target(Location.Spool, stores.spool),
      StorageReports.Target(Location.Bundles, stores.bundles),
      StorageReports.Target(Location.Basemap, stores.basemap),
      StorageReports.Target(Location.Logs, stores.logs, Some(logs))
    ) ++ stores.corpus.map(StorageReports.Target(Location.CorpusFolder, _)) ++ targets(stores.roots) ++
      stores.gazetteer

  def targets(roots: Roots): Vector[StorageReports.Target] =
    val agentHomes = roots.agents.orElse(roots.data / Key("agents"))
    roots.bundle.toVector.flatMap(home =>
      Vector(
        StorageReports.Target(Location.DatabaseCluster, roots.data / Key("pg")),
        StorageReports.Target(Location.Install, home, Some(install)),
        StorageReports.Target(Location.Converter, home / Key("converter"), Some(converter)),
        StorageReports.Target(Location.RelinkKit, home / Key("kit"), Some(relinkKit))
      )
    ) ++ Vector(
      StorageReports.Target(Location.Toolchain, roots.data / Key("toolchain"), Some(toolchain)),
      StorageReports.Target(Location.Plugins, roots.data / Key("plugins"), Some(plugins)),
      StorageReports.Target(Location.AgentHomes, agentHomes),
      StorageReports.Target(Location.CodexSessions, roots.codex.orElse(agentHomes / Key("codex/home")))
    )

  private def installed(
      location: Location,
      name: Contribution.Store.Name,
      label: Contribution.Store.Label,
      group: Contribution.Store.Group
  ): Contribution.Store = Contribution.Store(location, name, label, group, None, Vector.empty, Vector.empty)
