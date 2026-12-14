package com.histmersion
package domain.catalogue.places

import domain.catalogue.events.Event
import domain.kernel.database.ReadTx
import domain.kernel.problem.Problems
import kernel.Newtype

import io.github.iltotore.iron.constraint.any.Pure

final case class PictureCatalogue(
    places: Vector[PictureCatalogue.Site],
    events: Vector[PictureCatalogue.Occurrence],
    names: Vector[PictureCatalogue.Name],
    links: Vector[PictureCatalogue.Link],
    placements: Vector[PictureCatalogue.Placement]
)

object PictureCatalogue:
  private[catalogue] type Key = Key.T
  private[catalogue] object Key extends Newtype[String, Pure]:
    def order: Ordering[Key] = new Ordering[Key]:
      def compare(left: Key, right: Key): Int =
        val a = unwrap(left)
        val b = unwrap(right)
        var i = 0
        var j = 0
        var result = 0
        while i < a.length && j < b.length && result == 0 do
          val x = a.codePointAt(i)
          val y = b.codePointAt(j)
          result = Integer.compare(x, y)
          i += Character.charCount(x)
          j += Character.charCount(y)
        if result == 0 then Integer.compare(a.length - i, b.length - j) else result

  final case class Site(
      id: Place.Id,
      label: Place.Label,
      kind: Place.Kind,
      period: Place.Period,
      point: Option[Place.Point]
  )
  final case class Occurrence(
      id: Event.Id,
      label: Event.Label,
      wikidata: Option[Event.Wikidata],
      period: Place.Period
  )
  final case class Name(place: Place.Id, name: Place.Name.Value)
  final case class Link(
      place: Place.Id,
      scheme: Place.Link.Scheme,
      externalId: Place.Link.ExternalId,
      relation: Place.Link.Relation
  )
  final case class Placement(place: Place.Id, finding: FindingPlaces.Finding.Id)

  trait Repository:
    def snapshot(using ReadTx): Either[Problems, PictureCatalogue]
