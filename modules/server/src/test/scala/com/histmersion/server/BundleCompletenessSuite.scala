package com.histmersion
package server

import kernel.boundary.text.Show.shown
import server.data.Contributions
import util.data.exchange.Entry
import util.data.registry.{Contribution, OwnedTable, Registry}

import munit.FunSuite

final class BundleCompletenessSuite extends FunSuite:
  private def registry: Registry = Contributions.registry.fold(conflict => fail(conflict.toString), identity)

  private def carriedBy(contribution: Contribution): Vector[(OwnedTable, Entry.Name)] =
    contribution.tables.flatMap(table =>
      table.transfer match
        case OwnedTable.Transfer.Carried(entries) => entries.map(table -> _)
        case OwnedTable.Transfer.Derived(_) | OwnedTable.Transfer.Rebuildable(_) | OwnedTable.Transfer.Local(_) =>
          Vector.empty
    )

  test("every table a contribution owns is carried by one of its bundle entries or says why a bundle leaves it out"):
    def explanation(transfer: OwnedTable.Transfer): Option[String] = transfer match
      case OwnedTable.Transfer.Carried(entries)    => Option.when(entries.nonEmpty)("carried")
      case OwnedTable.Transfer.Derived(reason)     => Option.when(reason.shown.trim.nonEmpty)(reason.shown)
      case OwnedTable.Transfer.Rebuildable(reason) => Option.when(reason.shown.trim.nonEmpty)(reason.shown)
      case OwnedTable.Transfer.Local(reason)       => Option.when(reason.shown.trim.nonEmpty)(reason.shown)
    val unexplained = registry.contributions.flatMap(contribution =>
      contribution.tables.collect {
        case table if explanation(table.transfer).isEmpty =>
          s"${contribution.owner.shown}.${table.name.shown}: neither carried nor left out with a reason"
      }
    )
    assertEquals(unexplained, Vector.empty)

  test("a table is carried only by entries its own contribution registers"):
    val foreign = registry.contributions.flatMap(contribution =>
      carriedBy(contribution).collect {
        case (table, entry) if !contribution.carried.exists(_.name == entry) =>
          s"${contribution.owner.shown}.${table.name.shown}: ${entry.shown} is not one of its entries"
      }
    )
    assertEquals(foreign, Vector.empty)

  test("every registered entry lands in a table it is declared to carry"):
    val idle = registry.contributions.flatMap(contribution =>
      val landing = carriedBy(contribution).map(_._2).toSet
      contribution.carried.collect {
        case entry if !landing(entry.name) => s"${contribution.owner.shown}: ${entry.name.shown} carries no table"
      }
    )
    assertEquals(idle, Vector.empty)

  test("an entry's record table is carried by that entry"):
    val mismatched = registry.contributions.flatMap(contribution =>
      contribution.carried.flatMap(entry =>
        entry.table.toVector.collect {
          case table if !carriedBy(contribution).exists((owned, name) => owned.name == table && name == entry.name) =>
            s"${contribution.owner.shown}: ${entry.name.shown} records ${table.shown}, which does not name it"
        }
      )
    )
    assertEquals(mismatched, Vector.empty)

  test("the owner data a bundle once left out is now carried"):
    val carried = registry.contributions.flatMap(carriedBy).map((table, _) => table.name.shown).toSet
    Vector(
      "article_critique_reasons",
      "review_ledgers",
      "media_links",
      "assets",
      "queue_items",
      "assessments",
      "notes",
      "bookmarks",
      "read_marks",
      "place_overrides",
      "place_removals"
    ).foreach(table => assert(carried(table), table))
