package com.histmersion
package domain.media.imports

import domain.catalogue.gazetteer.Geocode
import domain.kernel.time.{Period, Year}
import domain.media.assets.PictureTarget
import kernel.Newtype

import io.github.iltotore.iron.constraint.any.Pure

final case class MediaMatch(
    record: MediaRecord,
    target: MediaMatch.Place,
    places: Map[Geocode.Key, Set[PictureTarget.Id]],
    ids: Map[MediaRecord.ExternalId, Set[PictureTarget.Id]]
):
  private def named: Vector[(MediaRecord.Geography, Set[PictureTarget.Id])] =
    record.geography.flatMap(field => field.key.map(key => field -> places.getOrElse(key, Set.empty)))

  private def basis(field: MediaRecord.Geography): MediaMatch.Basis = MediaMatch.Basis.of(
    s"${MediaRecord.Geography.Field.text(field.field)} = ${MediaRecord.Geography.Value.text(field.place)}"
  )

  def geography(rule: MediaMatch.Rule): Either[MediaMatch.Unmatched, MediaMatch.Basis] =
    import MediaMatch.Unmatched
    if named.isEmpty then Left(Unmatched.NoPlace)
    else
      rule match
        case MediaMatch.Rule.MostSpecific =>
          named.find(_._2.nonEmpty) match
            case None                                            => Left(Unmatched.NotOnMap)
            case Some((field, found)) if found == Set(target.id) => Right(basis(field))
            case Some((_, found)) if found(target.id)            => Left(Unmatched.Ambiguous)
            case Some(_)                                         => Left(Unmatched.AnotherPlace)
        case MediaMatch.Rule.AnyField =>
          named.find((field, _) => field.key.exists(target.keys)) match
            case None                                            => Left(Unmatched.NotThisPlace)
            case Some((field, found)) if found == Set(target.id) => Right(basis(field))
            case Some(_)                                         => Left(Unmatched.Ambiguous)

  def dated(basis: MediaMatch.Basis, latest: Option[Year]): Either[MediaMatch.Unmatched, MediaMatch.Basis] =
    import MediaMatch.Unmatched
    record.period match
      case None         => Left(Unmatched.NoDates)
      case Some(period) =>
        latest.filter(period.end.follows) match
          case Some(year) => Left(Unmatched.MadeAfter(year))
          case None       =>
            target.period match
              case None        => Left(Unmatched.NoPlacePeriod)
              case Some(place) =>
                val end =
                  latest.filter(year => !place.start.follows(year) && place.end.follows(year)).getOrElse(place.end)
                if period.start.follows(end) || place.start.follows(period.end) then Left(Unmatched.NoOverlap)
                else Right(MediaMatch.Basis.dated(basis, period, start = place.start, end = end))

  def museum(latest: Option[Year]): Either[MediaMatch.Unmatched, MediaMatch.Basis] =
    geography(MediaMatch.Rule.MostSpecific).flatMap(dated(_, latest))

  def map(latest: Year): Either[MediaMatch.Unmatched, MediaMatch.Basis] = record.period match
    case None                                       => Left(MediaMatch.Unmatched.NoMapDate)
    case Some(period) if period.end.follows(latest) => Left(MediaMatch.Unmatched.MadeAfter(latest))
    case Some(period) => geography(MediaMatch.Rule.AnyField).map(MediaMatch.Basis.map(_, period))

  def withIds(
      deeper: Set[MediaRecord.Geography.Field],
      latest: Option[Year]
  ): Either[MediaMatch.Unmatched, MediaMatch.Basis] =
    val found = record.ids.map(id => id -> ids.getOrElse(id, Set.empty)).filter(_._2.nonEmpty)
    val alone = found.find(_._2 == Set(target.id)).map((id, _) => MediaMatch.Basis.id(id))
    val finer = named.find((field, found) => deeper(field.field) && found.nonEmpty)
    val place = finer match
      case Some((field, found)) if found == Set(target.id) => Right(basis(field))
      case Some((field, found)) if !found(target.id)       => Left(MediaMatch.Unmatched.FinerAnother(field.field))
      case Some((field, _)) => alone.toRight(MediaMatch.Unmatched.FinerAmbiguous(field.field))
      case None             =>
        alone match
          case Some(basis)                           => Right(basis)
          case None if found.exists(_._2(target.id)) => Left(MediaMatch.Unmatched.IdAmbiguous)
          case None if found.nonEmpty                => Left(MediaMatch.Unmatched.IdAnother)
          case None                                  => geography(MediaMatch.Rule.MostSpecific)
    place.flatMap(dated(_, latest))

object MediaMatch:
  final case class Place(id: PictureTarget.Id, keys: Set[Geocode.Key], period: Option[Period])

  enum Rule derives CanEqual:
    case MostSpecific, AnyField

  enum Unmatched derives CanEqual:
    case NoPlace, NotOnMap, NotThisPlace, Ambiguous, AnotherPlace, NoDates, NoMapDate, NoPlacePeriod, NoOverlap,
      IdAmbiguous, IdAnother
    case MadeAfter(year: Year)
    case FinerAnother(field: MediaRecord.Geography.Field)
    case FinerAmbiguous(field: MediaRecord.Geography.Field)

  type Basis = Basis.T
  object Basis extends Newtype[String, Pure]:
    private[imports] def of(text: String): Basis = carry(text)
    private[imports] def text(basis: Basis): String = unwrap(basis)
    private def year(year: Year): String =
      if year.isBeforeCommonEra then s"${(-year.signed).toString} BCE" else s"${year.signed.toString} CE"
    private def years(start: Year, end: Year): String =
      if start.isBeforeCommonEra && end.isBeforeCommonEra then
        s"${(-start.signed).toString}–${(-end.signed).toString} BCE"
      else if !start.isBeforeCommonEra && !end.isBeforeCommonEra then
        s"${start.signed.toString}–${end.signed.toString} CE"
      else s"${year(start)}–${year(end)}"
    private[imports] def dated(basis: Basis, period: Period, start: Year, end: Year): Basis =
      carry(
        s"${unwrap(basis)}; ${years(start = period.start, end = period.end)} within ${years(start = start, end = end)}"
      )
    private[imports] def map(basis: Basis, period: Period): Basis =
      carry(s"${unwrap(basis)}; map of ${years(start = period.start, end = period.end)}")
    private[imports] def id(id: MediaRecord.ExternalId): Basis =
      carry(s"${id.scheme}:${id.id} (the record's place id)")
