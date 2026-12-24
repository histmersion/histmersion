package com.histmersion
package domain.library.search

import domain.catalogue.places.Place
import domain.kernel.database.{ReadTx, WriteTx}
import domain.kernel.problem.Problems
import domain.library.Citekey
import kernel.Newtype

import io.github.iltotore.iron.constraint.any.Pure

object SourcePlaces:
  final case class Link(citekey: Citekey, place: Place.Id) derives CanEqual

  object Link:
    given Ordering[Link] = Ordering.by[Link, Citekey](_.citekey).orElse(Ordering.by[Link, Place.Id](_.place))

  def of(placed: Vector[Search.Placed]): Vector[Link] =
    placed.flatMap(one => one.places.map(place => Link(citekey = one.finding.citekey, place = place))).distinct.sorted

  final case class Index private (byCitekey: Map[Citekey, Vector[Place.Id]], places: Vector[Place.Id]):
    def placesOf(citekey: Citekey): Vector[Place.Id] = byCitekey.getOrElse(citekey, Vector.empty)

  object Index:
    def empty: Index = Index(byCitekey = Map.empty, places = Vector.empty)

    def of(links: Vector[Link]): Index =
      val ordered = links.distinct.sorted
      val shared = ordered.map(_.place).distinct.map(place => place -> place).toMap
      Index(
        byCitekey = ordered.groupMap(_.citekey)(link => shared.getOrElse(link.place, link.place)),
        places = shared.keys.toVector.sorted
      )

  final case class Indexed(index: Index, gazetteer: Place.Gazetteer):
    def located(rows: Vector[Tree.Row]): Tree.Located =
      Tree.Located(rows = rows.map(row => row.placedAt(index.placesOf(row.citekey))), gazetteer = gazetteer)

  private[search] def indexes(unit: Histogram.Unit, filter: Filter, places: Tree.Places): Boolean =
    val sourced = unit match
      case Histogram.Unit.Sources | Histogram.Unit.Starts => true
      case Histogram.Unit.Findings                        => false
    sourced && places == Tree.Places.Listed && !filter.placeCriteria

  type Count = Count.T
  object Count extends Newtype[Int, Pure]:
    def of(links: Vector[Link]): Count = carry(links.size)

    private[search] def written(rows: Int): Count = carry(rows)

  final case class Drift(citekey: Citekey, missing: Count, stale: Count, labels: Count) derives CanEqual

  final case class Rebuilt(links: Count) derives CanEqual

  trait Repository:
    def drift(using ReadTx): Either[Problems, Vector[Drift]]
    def rebuild(using WriteTx): Either[Problems, Rebuilt]
