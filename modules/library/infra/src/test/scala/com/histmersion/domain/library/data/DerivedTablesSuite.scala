package com.histmersion
package domain.library.data

import util.data.maintenance.CacheSpec
import util.database.{Migrator, Schema}

import munit.FunSuite

final class DerivedTablesSuite extends FunSuite:
  private def derivedOnly: Set[Schema.Table] = Migrator.derivedOnly.values.flatten.toSet

  private def cached(event: CacheSpec.Event): Set[Schema.Table] =
    LibraryProtocol.contribution.caches
      .filter(_.stale.contains(event))
      .flatMap(_.holding match
        case CacheSpec.Holding.InTables(tables)                           => tables
        case CacheSpec.Holding.InMemory | CacheSpec.Holding.InStore(_, _) => Vector.empty)
      .toSet

  test("every table of a derived-only migration is a library cache rebuilt after a restore, its rows left out"):
    assert(derivedOnly.nonEmpty)
    assertEquals(derivedOnly -- cached(CacheSpec.Event.Restored), Set.empty[Schema.Table])
    assertEquals(derivedOnly -- LibraryProtocol.contribution.backup.rowsLeftOut.toSet, Set.empty[Schema.Table])
    assertEquals(derivedOnly -- LibraryProtocol.contribution.tables.map(_.name).toSet, Set.empty[Schema.Table])
    assert(LibraryProtocol.contribution.carried.flatMap(_.table).toSet.intersect(derivedOnly).isEmpty)
