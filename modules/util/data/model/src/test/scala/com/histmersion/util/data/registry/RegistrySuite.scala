package com.histmersion
package util.data.registry

import com.histmersion.util.storage.{Key, Location}
import munit.FunSuite

final class RegistrySuite extends FunSuite:
  private def store(location: Location, cache: Contribution.Cache.Name): Contribution.Store = Contribution.Store(
    location = location,
    name = Contribution.Store.Name("cache"),
    label = Contribution.Store.Label("Cache"),
    group = Contribution.Store.Group("caches"),
    shrink = None,
    files = Vector.empty,
    caches = Vector(Contribution.Cache(cache, Contribution.Cache.Label("Tiles"), Key("tiles")))
  )

  private def first: Contribution = Contribution(
    Contribution.Owner("catalogue"),
    Vector(store(Location.Basemap, Contribution.Cache.Name("tiles")))
  )

  test("registration preserves owner and store order, including each cache's holding"):
    val second =
      Contribution(Contribution.Owner("library"), Vector(store(Location.Spool, Contribution.Cache.Name("spool"))))
    val registry = Registry.from(Vector(first, second)).getOrElse(fail("registration refused"))
    assertEquals(
      registry.stores.map((owner, value) => (owner, value.location)),
      Vector(Contribution.Owner("catalogue") -> Location.Basemap, Contribution.Owner("library") -> Location.Spool)
    )
    assertEquals(registry.at(Location.Basemap), first.stores.headOption)
    assertEquals(registry.at(Location.Backups), None)

  test("an owner, store location and cache name may each be registered only once"):
    assertEquals(Registry.from(Vector(first, first)), Left(Registry.Conflict.DuplicateOwner(first.owner)))
    val sameStore = Contribution(Contribution.Owner("library"), first.stores)
    assertEquals(Registry.from(Vector(first, sameStore)), Left(Registry.Conflict.DuplicateStore(Location.Basemap)))
    val sameCache =
      Contribution(Contribution.Owner("library"), Vector(store(Location.Spool, Contribution.Cache.Name("tiles"))))
    assertEquals(
      Registry.from(Vector(first, sameCache)),
      Left(Registry.Conflict.DuplicateCache(Contribution.Cache.Name("tiles")))
    )

  test("an empty registry owns no store"):
    assertEquals(Registry.from(Vector.empty).map(_.stores), Right(Vector.empty))
