package com.histmersion
package domain.media.assets

import api.kernel.creator.Creation
import api.kernel.time.Year as WireYear
import api.media.assets.{Asset as WireAsset, Blob}
import domain.catalogue.places.Place
import domain.kernel.creator.Creator
import domain.kernel.entity.Revision
import domain.kernel.geo.{Latitude, Longitude}
import domain.kernel.grant.Granted
import domain.kernel.problem.{Outcome, Problem as KernelProblem, Problems}
import domain.kernel.rights.Licence
import domain.kernel.time.Year
import kernel.{Newtype, Refusal}
import util.nonempty.NonEmptyVector

final class FigureControllers(reads: ReadService, assets: AssetService, creation: Creator -> Creation):
  import FigureControllers.*

  def figures(source: WireAsset.Source): Either[Problems, Vector[WireAsset.Info]] =
    reads
      .figures(Asset.Source.lift.carried(source))
      .map(
        _.map(found =>
          WireAsset.Info(
            name = WireAsset.Name.lift.carried(found.name),
            mime = WireAsset.Mime.lift.carried(found.mime),
            bytes = WireAsset.ByteCount.lift.carried(found.size),
            sha256 = WireAsset.Sha256.lift.carried(found.sha256),
            width = found.width.map(WireAsset.Width.lift.carried(_)),
            height = found.height.map(WireAsset.Height.lift.carried(_))
          )
        )
      )

  def detail(source: WireAsset.Source, name: WireAsset.Name): Either[Problems, WireAsset] =
    reads.detail(Asset.Source.lift.carried(source), Name.lift.carried(name)).map(wire)

  def file(source: WireAsset.Source, name: WireAsset.Name): Either[Problems, (Blob.Bytes, WireAsset.Mime)] =
    assets
      .detail(Asset.Source.lift.carried(source), Name.safe(Name.text(Name.lift.carried(name))))
      .left
      .map(_.map {
        case Asset.Problem.MissingFigure(_, _) | Asset.Problem.MissingSource(_) =>
          Problem.NoFile(Asset.Source.lift.carried(source), Name.lift.carried(name))
        case other => other
      })
      .map(found => (Blob.Bytes.lift.carried(found.figure.bytes), WireAsset.Mime.lift.carried(found.figure.mime)))

  def patch(source: WireAsset.Source, name: WireAsset.Name, input: WireAsset.Patch)(using
      Granted.MediaWrite
  ): Either[Problems, WireAsset] =
    for
      geometry <- point(input.lat, input.lon)
      start <- year(input.periodStart)
      end <- year(input.periodEnd)
      stored <- assets.patch(
        Asset.Source.lift.carried(source),
        Name.lift.carried(name),
        Asset.Patch(
          revision = Revision.lift.carried(input.revision),
          kind = input.kind.map(_.map(domainKind)),
          caption = input.caption.map(_.map(Asset.Caption.lift.carried(_))),
          statement = input.license.map(_.map(Licence.Statement.lift.carried(_))),
          geometry = geometry,
          start = start,
          end = end
        ),
        Creator.Unattributed(Creator.Surface.Rest)
      )
    yield wire(Asset.Description.of(stored))

  private def wire(found: Asset.Description): WireAsset = WireAsset(
    uid = WireAsset.Uid.lift.carried(found.uid),
    revision = WireAsset.Revision.lift.carried(found.revision),
    name = WireAsset.Name.lift.carried(found.name),
    mime = WireAsset.Mime.lift.carried(found.mime),
    bytes = WireAsset.ByteCount.lift.carried(found.size),
    sha256 = WireAsset.Sha256.lift.carried(found.sha256),
    width = found.width.map(WireAsset.Width.lift.carried(_)),
    height = found.height.map(WireAsset.Height.lift.carried(_)),
    kind = found.kind.map(wireKind),
    caption = found.caption.map(WireAsset.Caption.lift.carried(_)),
    license = found.statement.map(WireAsset.License.lift.carried(_)),
    lat = found.point.map(point => WireAsset.Latitude.lift.carried(point.lat)),
    lon = found.point.map(point => WireAsset.Longitude.lift.carried(point.lon)),
    periodStart = found.period.start.map(WireYear.lift.carried(_)),
    periodEnd = found.period.end.map(WireYear.lift.carried(_)),
    creator = creation(found.creator),
    createdAt = found.created.map(WireAsset.At.lift.carried(_))
  )

object FigureControllers:
  enum Problem extends KernelProblem derives CanEqual:
    case Malformed(newtype: Newtype.Name)
    case NoFile(source: Asset.Source, name: Name)
    def outcome: Outcome = this match
      case Malformed(_) => Outcome.Usage
      case NoFile(_, _) => Outcome.NotFound

  private def refused[T](refusal: Refusal[T]): Problems = NonEmptyVector.one(Problem.Malformed(refusal.newtype))

  private def year(input: Option[Option[WireYear]]): Either[Problems, Option[Option[Year]]] = input match
    case Some(Some(year)) => Year.lift.parsed(year).left.map(refused).map(year => Some(Some(year)))
    case Some(None)       => Right(Some(None))
    case None             => Right(None)

  private def point(
      lat: Option[Option[WireAsset.Latitude]],
      lon: Option[Option[WireAsset.Longitude]]
  ): Either[Problems, Option[Option[Asset.Geometry]]] =
    (lat, lon) match
      case (Some(None), _) | (_, Some(None))  => Right(Some(None))
      case (Some(Some(lat)), Some(Some(lon))) =>
        for
          latitude <- Latitude.lift.parsed(lat).left.map(refused)
          longitude <- Longitude.lift.parsed(lon).left.map(refused)
        yield Some(
          Some(Asset.Geometry.point(Place.Point(Place.Lat.lift.carried(latitude), Place.Lon.lift.carried(longitude))))
        )
      case _ => Right(None)

  private def wireKind(kind: Asset.Kind): WireAsset.Kind = kind match
    case Asset.Kind.Figure => WireAsset.Kind.Figure
    case Asset.Kind.Photo  => WireAsset.Kind.Photo
    case Asset.Kind.Map    => WireAsset.Kind.Map
    case Asset.Kind.Plan   => WireAsset.Kind.Plan
    case Asset.Kind.Scan   => WireAsset.Kind.Scan

  private def domainKind(kind: WireAsset.Kind): Asset.Kind = kind match
    case WireAsset.Kind.Figure => Asset.Kind.Figure
    case WireAsset.Kind.Photo  => Asset.Kind.Photo
    case WireAsset.Kind.Map    => Asset.Kind.Map
    case WireAsset.Kind.Plan   => Asset.Kind.Plan
    case WireAsset.Kind.Scan   => Asset.Kind.Scan
