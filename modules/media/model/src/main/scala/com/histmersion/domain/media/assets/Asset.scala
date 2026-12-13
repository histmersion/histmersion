package com.histmersion
package domain.media.assets

import domain.kernel.creator.Creator
import domain.kernel.database.{ReadTx, WriteTx}
import domain.kernel.entity.{Id, Revision}
import domain.kernel.problem.{Outcome, Problem as KernelProblem, Problems}
import domain.kernel.rights.Licence
import domain.kernel.time.Year
import kernel.Newtype
import util.identity.Origin as InstanceOrigin

import io.github.iltotore.iron.constraint.any.Pure

import java.time.{Clock, Instant}
import java.time.temporal.ChronoUnit

final case class Asset(
    uid: Id[Asset],
    revision: Revision[Asset],
    origin: Asset.Origin,
    figure: NewFigure,
    kind: Option[Asset.Kind],
    caption: Option[Asset.Caption],
    rights: Rights,
    period: Asset.Period,
    geometry: Option[Asset.Geometry],
    thumbnail: Option[NewFigure],
    retrieved: Option[Asset.Retrieved],
    provenance: Asset.Provenance
)

object Asset:
  enum Origin derives CanEqual:
    case Source(source: Asset.Source)
    case Provider(provider: Asset.Provider, key: Key, page: Option[Url], original: Option[Url])

  enum Kind derives CanEqual:
    case Figure, Photo, Map, Plan, Scan

  type Source = Source.T
  object Source extends Newtype[String, Pure]

  type Provider = Provider.T
  object Provider extends Newtype[String, Pure]

  type Key = Key.T
  object Key extends Newtype[String, Pure]

  type Url = Url.T
  object Url extends Newtype[String, Pure]

  type Caption = Caption.T
  object Caption extends Newtype[String, Pure]

  type Geometry = Geometry.T
  object Geometry extends Newtype[String, Pure]

  type Retrieved = Retrieved.T
  object Retrieved extends Newtype[Instant, Pure]

  type Time = Time.T
  object Time extends Newtype[Instant, Pure]:
    def of(clock: Clock): Time = carry(clock.instant())
    private[media] def serial(at: Time): Serial =
      Serial.of(ChronoUnit.MICROS.between(Instant.EPOCH, unwrap(at)))

  type Serial = Serial.T
  object Serial extends Newtype[Long, Pure]:
    private[assets] def of(micros: Long): Serial = carry(micros)

  final case class Provenance(creator: Creator, created: Option[Time], updated: Time, origin: Id[InstanceOrigin])

  final case class Known(uid: Id[Asset], revision: Revision[Asset], rights: Rights)

  final case class Saved(asset: Asset, change: Saved.Change)

  object Saved:
    enum Change derives CanEqual:
      case Inserted, Updated

  final case class Patch(
      revision: Revision[Asset],
      kind: Option[Kind],
      caption: Option[Caption],
      statement: Option[Licence.Statement],
      geometry: Option[Geometry],
      start: Option[Year],
      end: Option[Year]
  )

  trait Repository:
    def figures(source: Source)(using ReadTx): Either[Problems, Vector[Asset]]
    def find(uid: Id[Asset])(using ReadTx): Either[Problems, Option[Asset]]
    def locked(uid: Id[Asset])(using WriteTx): Either[Problems, Asset]
    def named(source: Source, name: Name)(using ReadTx): Either[Problems, Option[Asset]]
    def provider(provider: Provider, key: Key)(using ReadTx): Either[Problems, Option[Asset]]
    def known(provider: Provider, keys: Vector[Key])(using ReadTx): Either[Problems, Map[Key, Known]]
    def insert(asset: Asset)(using WriteTx): Either[Problems, Asset]
    def rewrite(asset: Asset, expected: Revision[Asset])(using WriteTx): Either[Problems, Asset]
    def remove(asset: Asset)(using WriteTx): Either[Problems, Unit]

  def revision(at: Time): Revision[Asset] = Revision.lift.carried(Time.serial(at))

  final case class Period private (
      start: Option[Year],
      end: Option[Year],
      private[media] val definition: Period.Definition
  ) derives CanEqual

  object Period:
    enum Definition derives CanEqual:
      case Unspecified, Stated

    def from(start: Option[Year], end: Option[Year]): Either[Problem, Period] =
      if start.exists(a => end.exists(a.follows)) then Left(Problem.InvertedPeriod)
      else
        Right(
          new Period(start, end, if start.isDefined || end.isDefined then Definition.Stated else Definition.Unspecified)
        )

    private[media] def stated(start: Option[Year], end: Option[Year]): Either[Problem, Period] =
      from(start = start, end = end).map(period => new Period(period.start, period.end, Definition.Stated))

    def open: Period = new Period(None, None, Definition.Unspecified)

  enum Problem extends KernelProblem derives CanEqual:
    case InvertedPeriod
    case Missing(uid: Id[Asset])
    case MissingFigure(source: Source, name: Name)
    case MissingSource(source: Source)
    case MissingTarget(target: PictureTarget)
    case MissingThumbnail(uid: Id[Asset])
    case Conflict(uid: Id[Asset])

    def outcome: Outcome = this match
      case InvertedPeriod                                                                               => Outcome.Usage
      case Missing(_) | MissingFigure(_, _) | MissingSource(_) | MissingTarget(_) | MissingThumbnail(_) =>
        Outcome.NotFound
      case Conflict(_) => Outcome.Conflict
