package com.histmersion
package domain.media.imports

import domain.catalogue.gazetteer.Geocode
import domain.kernel.problem.Problem
import domain.kernel.rights.Attribution as StatedAttribution
import domain.kernel.time.Year
import domain.media.assets.{Asset, MediaRole, PictureTarget}
import kernel.Newtype

import hearth.kindlings.optics.syntax.*
import io.github.iltotore.iron.constraint.any.Pure

final case class MediaImporter(
    rule: MediaImporter.Rule,
    policy: LicencePolicy,
    perTarget: MediaImporter.Limit,
    latest: Option[Year]
):
  def judge(
      use: MediaImporter.Use,
      place: MediaMatch.Place,
      names: Map[Geocode.Key, Set[PictureTarget.Id]],
      ids: Map[MediaRecord.ExternalId, Set[PictureTarget.Id]]
  ): Either[MediaImporter.Rejection, MediaImporter.Accepted] =
    val record = use.record
    val allowed = record.withheld match
      case Some(reason) => Left(MediaImporter.Rejection.Withheld(reason))
      case None         =>
        record.rights.left.map(MediaImporter.Rejection.Attribution.apply).flatMap { rights =>
          policy.admit(rights.licence).toRight(MediaImporter.Rejection.Licence(record.key)).map(_ => rights)
        }
    allowed.flatMap { rights =>
      val matching = MediaMatch(record, place, names, ids)
      val basis = rule match
        case MediaImporter.Rule.Own              => Right(use.basis)
        case MediaImporter.Rule.Museum           => matching.museum(latest).map(Some(_))
        case MediaImporter.Rule.Map(maximum)     => matching.map(maximum).map(Some(_))
        case MediaImporter.Rule.PlaceIds(deeper) => matching.withIds(deeper, latest).map(Some(_))
      basis.left.map(MediaImporter.Rejection.Match.apply).map(note => MediaImporter.Accepted(use, rights, note))
    }

  def plan(
      uses: Vector[MediaImporter.Use],
      places: Map[PictureTarget, MediaMatch.Place],
      names: Map[Geocode.Key, Set[PictureTarget.Id]],
      ids: Map[MediaRecord.ExternalId, Set[PictureTarget.Id]]
  ): MediaImporter.Plan =
    val distinct = rule match
      case MediaImporter.Rule.Own                                                                 => uses
      case MediaImporter.Rule.Museum | MediaImporter.Rule.Map(_) | MediaImporter.Rule.PlaceIds(_) =>
        uses.distinctBy(use => (use.target, use.record.key))
    val decisions = distinct.map { use =>
      val decision = places.get(use.target) match
        case Some(place)                            => judge(use, place, names, ids)
        case None if rule == MediaImporter.Rule.Own =>
          judge(use, MediaMatch.Place(use.target.key, Set.empty, None), names, ids)
        case None => Left(MediaImporter.Rejection.MissingPlace(use.target))
      MediaImporter.Decision(use, decision)
    }
    val accepted = decisions.flatMap(_.result.toOption)
    val kept = rule match
      case MediaImporter.Rule.Own                                                                 => accepted
      case MediaImporter.Rule.Museum | MediaImporter.Rule.Map(_) | MediaImporter.Rule.PlaceIds(_) =>
        accepted.filter { item =>
          val ranked = accepted.filter(_.use.target == item.use.target)
          MediaImporter.Limit.take(perTarget, ranked).contains(item)
        }
    MediaImporter.Plan(decisions, kept)

  def completed(
      previous: MediaImporter.Accepted,
      record: MediaRecord,
      place: MediaMatch.Place,
      names: Map[Geocode.Key, Set[PictureTarget.Id]],
      ids: Map[MediaRecord.ExternalId, Set[PictureTarget.Id]]
  ): Either[MediaImporter.Rejection, MediaImporter.Accepted] =
    if previous.use.record.key != record.key then Left(MediaImporter.Rejection.ChangedKey(previous.use.record.key))
    else judge(previous.use.withRecord(record), place, names, ids)

object MediaImporter:
  enum Rule derives CanEqual:
    case Own, Museum
    case Map(maximum: Year)
    case PlaceIds(deeper: Set[MediaRecord.Geography.Field])

  type Limit = Limit.T
  object Limit extends Newtype[Int, Pure]:
    private[imports] def take[A](limit: Limit, values: Vector[A]): Vector[A] = values.take(unwrap(limit).max(0))

  final case class Use(
      target: PictureTarget,
      record: MediaRecord,
      role: MediaRole,
      basis: Option[MediaMatch.Basis],
      note: Option[MediaImporter.Note] = None
  ):
    private[imports] def withRecord(record: MediaRecord): Use =
      this.modify(_.record).setTo(record)

  type Note = Note.T
  object Note extends Newtype[String, Pure]

  final case class Accepted(use: Use, rights: StatedAttribution, basis: Option[MediaMatch.Basis])

  final case class Decision(use: Use, result: Either[Rejection, Accepted])

  final case class Plan(decisions: Vector[Decision], kept: Vector[Accepted]):
    def files: Vector[Asset.Key] = kept.map(_.use.record.key).distinct

    def revoked(known: Set[Asset.Key]): Vector[Decision] =
      decisions
        .filter(decision =>
          known(decision.use.record.key) && (decision.result match
            case Left(Rejection.Withheld(_) | Rejection.Attribution(_) | Rejection.Licence(_))             => true
            case Left(Rejection.Match(_) | Rejection.MissingPlace(_) | Rejection.ChangedKey(_)) | Right(_) => false)
        )
        .distinctBy(_.use.record.key)

  enum Rejection derives CanEqual:
    case Withheld(reason: MediaRecord.Withheld)
    case Attribution(reason: Problem)
    case Licence(key: Asset.Key)
    case Match(reason: MediaMatch.Unmatched)
    case MissingPlace(target: PictureTarget)
    case ChangedKey(key: Asset.Key)
