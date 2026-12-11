package com.histmersion
package domain.catalogue.data

import util.basemap.Basemap
import util.data.registry.Contribution
import util.storage.Location

object CatalogueData:
  def contribution: Contribution = Contribution(
    Contribution.Owner("catalogue"),
    Vector(
      plain(
        Location.GazetteerExtracts,
        Contribution.Store.Name("gazetteer"),
        Contribution.Store.Label("gazetteer extracts (cache)"),
        Some(Contribution.Store.Advice("delete the cached extracts — histmersion places load fetches them again"))
      ),
      plain(
        Location.GazetteerFolder,
        Contribution.Store.Name("gazetteer-data"),
        Contribution.Store.Label("gazetteer folder (data)"),
        None
      ),
      plain(
        Location.GazetteerDrop,
        Contribution.Store.Name("gazetteer-lpf"),
        Contribution.Store.Label("gazetteer LPF drop folder"),
        None
      ),
      basemap
    )
  )

  private def plain(
      location: Location,
      name: Contribution.Store.Name,
      label: Contribution.Store.Label,
      shrink: Option[Contribution.Store.Advice]
  ): Contribution.Store =
    Contribution.Store(location, name, label, Contribution.Store.Group("caches"), shrink, Vector.empty, Vector.empty)

  private def basemap: Contribution.Store = Contribution.Store(
    location = Location.Basemap,
    name = Contribution.Store.Name("basemap"),
    label = Contribution.Store.Label("terrain base map (cache)"),
    group = Contribution.Store.Group("caches"),
    shrink =
      Some(Contribution.Store.Advice("histmersion basemap rm (one layer: histmersion basemap rm --layer <name>)")),
    files = Basemap.Layer.values.toVector.map(layer =>
      Contribution.Store.File(layer.archive, Contribution.Store.File.Label.lift.carried(layer.wire), Some(layer.work))
    ),
    caches = Vector(
      cache(Contribution.Cache.Name("relief-cache"), Contribution.Cache.Label("relief cache"), Basemap.Layer.Terrain),
      cache(Contribution.Cache.Name("map-cache"), Contribution.Cache.Label("map cache"), Basemap.Layer.Vector),
      cache(
        Contribution.Cache.Name("sea-floor-cache"),
        Contribution.Cache.Label("sea-floor cache"),
        Basemap.Layer.Bathymetry
      )
    )
  )

  private def cache(
      name: Contribution.Cache.Name,
      label: Contribution.Cache.Label,
      layer: Basemap.Layer
  ): Contribution.Cache =
    Contribution.Cache(name, label, layer.cache)
