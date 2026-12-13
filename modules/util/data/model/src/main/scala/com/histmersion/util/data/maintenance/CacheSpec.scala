package com.histmersion
package util.data.maintenance

import util.data.registry.Contribution
import util.database.Schema
import util.storage.{Key, Location}

final case class CacheSpec(
    name: Contribution.Cache.Name,
    label: Contribution.Cache.Label,
    holding: CacheSpec.Holding,
    stale: Vector[CacheSpec.Event]
) derives CanEqual

object CacheSpec:
  enum Holding derives CanEqual:
    case InMemory
    case InTables(tables: Vector[Schema.Table])
    case InStore(location: Location, key: Key)

  enum Event derives CanEqual:
    case Restored, Expired

  def stored(location: Location, cache: Contribution.Cache): CacheSpec = CacheSpec(
    name = cache.name,
    label = cache.label,
    holding = Holding.InStore(location = location, key = cache.key),
    stale = Vector.empty
  )
