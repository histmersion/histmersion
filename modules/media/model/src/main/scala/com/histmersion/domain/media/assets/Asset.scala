package com.histmersion
package domain.media.assets

import domain.catalogue.places.Place
import domain.kernel.creator.Creator
import domain.kernel.database.{ReadTx, WriteTx}
import domain.kernel.entity.{Id, Revision}
import domain.kernel.problem.{Outcome, Problem as KernelProblem, Problems}
import domain.kernel.rights.Licence
import domain.kernel.time.Year
import kernel.Newtype
import util.identity.Origin as InstanceOrigin
import util.identity.Record

import io.github.iltotore.iron.constraint.any.Pure

import java.time.{Clock, Instant}
import java.time.temporal.ChronoUnit

import scala.collection.immutable.ArraySeq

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
) derives CanEqual

object Asset:
  enum Origin derives CanEqual:
    case Source(source: Asset.Source, page: Option[Url] = None, original: Option[Url] = None)
    case Provider(provider: Asset.Provider, key: Key, page: Option[Url], original: Option[Url])

    private[media] def belongsTo(source: Asset.Source): Boolean = this match
      case Origin.Source(key, _, _)    => key == source
      case Origin.Provider(_, _, _, _) => false

  enum Kind derives CanEqual:
    case Figure, Photo, Map, Plan, Scan

  type Source = Source.T
  object Source extends Newtype[String, Pure]:
    private[media] def trimmed(source: Source): Source = carry(unwrap(source).trim)

  type Provider = Provider.T
  object Provider extends Newtype[String, Pure]

  type Key = Key.T
  object Key extends Newtype[String, Pure]:
    def nonblank(key: Key): Option[Key] = Option(unwrap(key).trim).filter(_.nonEmpty).map(carry)
    private[media] def ordered(keys: Vector[Key]): Vector[Key] =
      Name.ordered(keys.map(Name.lift.carried(_))).map(Key.lift.carried(_))
    private[assets] def text(key: Key): String = unwrap(key)

  type Url = Url.T
  object Url extends Newtype[String, Pure]:
    private[media] def calibre(key: Key): Url = carry(s"calibre:book/${Key.text(key)}")

  type Caption = Caption.T
  object Caption extends Newtype[String, Pure]

  type Geometry = Geometry.Value
  object Geometry:
    sealed trait Value:
      def position: Option[Place.Point]
      private[media] def fold[A](point: Place.Point => A, shape: Wkb => A): A

    final private case class Point(value: Place.Point) extends Value:
      def position: Option[Place.Point] = Some(value)
      private[media] def fold[A](point: Place.Point => A, shape: Wkb => A): A = point(value)

    final private case class Shape(written: Wkb, position: Option[Place.Point]) extends Value:
      private[media] def fold[A](point: Place.Point => A, shape: Wkb => A): A = shape(written)

    type Wkb = Wkb.T
    object Wkb extends Newtype[ArraySeq[Byte], Pure]

    enum Form derives CanEqual:
      case Point, Shape

    def point(position: Place.Point): Geometry = Point(position)

    private[media] def stored(wkb: Wkb, position: Option[Place.Point], form: Form): Geometry = position match
      case Some(point) if form == Form.Point => Point(point)
      case Some(point)                       => Shape(wkb, Some(point))
      case None                              => Shape(wkb, None)

  type Retrieved = Retrieved.T
  object Retrieved extends Newtype[Instant, Pure]

  type Time = Time.T
  object Time extends Newtype[Instant, Pure]:
    def of(clock: Clock): Time = carry(clock.instant())
    private[media] def advanced(stored: Time, offered: Time): Time =
      carry(
        if unwrap(offered).isAfter(unwrap(stored)) then unwrap(offered) else unwrap(stored).plus(1L, ChronoUnit.MICROS)
      )
    private[media] def serial(at: Time): Serial =
      Serial.of(ChronoUnit.MICROS.between(Instant.EPOCH, unwrap(at)))

  type Serial = Serial.T
  object Serial extends Newtype[Long, Pure]:
    private[assets] def of(micros: Long): Serial = carry(micros)

  final case class Provenance(creator: Creator, created: Option[Time], updated: Time, origin: Id[InstanceOrigin])

  final case class Known(uid: Id[Asset], revision: Revision[Asset], rights: Rights)

  final case class Identity(uid: Id[Record], name: Name, caption: Option[Caption])

  final case class Description(
      uid: Id[Asset],
      revision: Revision[Asset],
      name: Name,
      mime: Mime,
      size: Bytes.Size,
      sha256: Bytes.Digest,
      width: Option[NewFigure.Width],
      height: Option[NewFigure.Height],
      kind: Option[Kind],
      caption: Option[Caption],
      statement: Option[Licence.Statement],
      period: Period,
      point: Option[Place.Point],
      creator: Creator,
      created: Option[Time]
  )

  object Description:
    private[media] def of(asset: Asset): Description = Description(
      uid = asset.uid,
      revision = asset.revision,
      name = asset.figure.name,
      mime = asset.figure.mime,
      size = Bytes.size(asset.figure.bytes),
      sha256 = asset.figure.sha256,
      width = asset.figure.width,
      height = asset.figure.height,
      kind = asset.kind,
      caption = asset.caption,
      statement = asset.rights.statement,
      period = asset.period,
      point = asset.geometry.flatMap(_.position),
      creator = asset.provenance.creator,
      created = asset.provenance.created
    )

  final case class Saved(asset: Asset, change: Saved.Change)

  object Saved:
    enum Change derives CanEqual:
      case Inserted, Updated

  final case class Patch(
      revision: Revision[Asset],
      kind: Option[Option[Kind]],
      caption: Option[Option[Caption]],
      statement: Option[Option[Licence.Statement]],
      geometry: Option[Option[Geometry]],
      start: Option[Option[Year]],
      end: Option[Option[Year]]
  )

  trait Repository:
    def figures(source: Source)(using ReadTx): Either[Problems, Vector[Asset]]
    def find(uid: Id[Asset])(using ReadTx): Either[Problems, Option[Asset]]
    def locked(uid: Id[Asset])(using WriteTx): Either[Problems, Asset]
    def named(source: Source, name: Name)(using ReadTx): Either[Problems, Option[Asset]]
    def provider(provider: Provider, key: Key)(using ReadTx): Either[Problems, Option[Asset]]
    def known(provider: Provider, keys: Vector[Key])(using ReadTx): Either[Problems, Map[Key, Known]]
    def insert(asset: Asset)(using WriteTx): Either[Problems, Asset]
    def carried(asset: Asset, expected: Option[Revision[Asset]])(using WriteTx): Either[Problems, Unit]
    def retain(asset: Asset)(using WriteTx): Either[Problems, Unit]
    def rewrite(asset: Asset, expected: Revision[Asset])(using WriteTx): Either[Problems, Asset]
    def revise(asset: Asset, expected: Revision[Asset])(using WriteTx): Either[Problems, Asset]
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
    case InvertedFigurePeriod(source: Source, name: Name, start: Year, end: Year)
    case Missing(uid: Id[Asset])
    case MissingFigure(source: Source, name: Name)
    case MissingSource(source: Source)
    case InvalidSource(source: Source)
    case MissingTarget(target: PictureTarget)
    case MissingThumbnail(uid: Id[Asset])
    case EmptyGeometry(uid: Id[Asset])
    case Conflict(uid: Id[Asset])

    def outcome: Outcome = this match
      case InvertedPeriod | InvertedFigurePeriod(_, _, _, _) | InvalidSource(_)                         => Outcome.Usage
      case Missing(_) | MissingFigure(_, _) | MissingSource(_) | MissingTarget(_) | MissingThumbnail(_) =>
        Outcome.NotFound
      case Conflict(_)      => Outcome.Conflict
      case EmptyGeometry(_) => Outcome.Fault
