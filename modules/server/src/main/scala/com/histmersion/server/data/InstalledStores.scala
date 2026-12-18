package com.histmersion
package server.data

import util.data.registry.Contribution
import util.storage.Location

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

  private def installed(
      location: Location,
      name: Contribution.Store.Name,
      label: Contribution.Store.Label,
      group: Contribution.Store.Group
  ): Contribution.Store = Contribution.Store(location, name, label, group, None, Vector.empty, Vector.empty)
