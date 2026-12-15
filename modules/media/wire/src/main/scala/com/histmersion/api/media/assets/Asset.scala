package com.histmersion
package api.media.assets

import api.kernel.Markdown
import api.kernel.creator.Creation
import api.kernel.time.Year
import kernel.Newtype
import kernel.boundary.json.NewtypeJson.given
import kernel.boundary.json.WireConfig.given
import kernel.boundary.text.Show.shown

import hearth.kindlings.jsoniterderivation.KindlingsJsonValueCodec
import hearth.kindlings.jsoniterderivation.annotations.named
import hearth.kindlings.tapirschemaderivation.KindlingsSchema
import io.github.iltotore.iron.constraint.any.Pure

import java.time.Instant
import java.time.temporal.ChronoUnit
import java.util.UUID

final case class Asset(
    uid: Asset.Uid,
    revision: Asset.Revision,
    name: Asset.Name,
    mime: Asset.Mime,
    bytes: Asset.ByteCount,
    sha256: Asset.Sha256,
    width: Option[Asset.Width],
    height: Option[Asset.Height],
    kind: Option[Asset.Kind],
    caption: Option[Asset.Caption],
    license: Option[Asset.License],
    lat: Option[Asset.Latitude],
    lon: Option[Asset.Longitude],
    periodStart: Option[Year],
    periodEnd: Option[Year],
    creator: Creation,
    createdAt: Option[Asset.At]
) derives KindlingsJsonValueCodec,
      KindlingsSchema

object Asset:
  export Write.{Input, Patch}

  type Uid = Uid.T
  object Uid extends Newtype[UUID, Pure]
  type Revision = Revision.T
  object Revision extends Newtype[Long, Pure]
  type Source = Source.T
  object Source extends Newtype[String, Pure]:
    def unpadded(source: Source): Option[Source] =
      Option.when(unwrap(source).nonEmpty && unwrap(source) == unwrap(source).trim)(source)
  type Name = Name.T
  object Name extends Newtype[String, Pure]
  type Mime = Mime.T
  object Mime extends Newtype[String, Pure]
  type ByteCount = ByteCount.T
  object ByteCount extends Newtype[Long, Pure]:
    private[assets] def noun(count: ByteCount): String = if unwrap(count) == 1L then "byte" else "bytes"
  type Sha256 = Sha256.T
  object Sha256 extends Newtype[String, Pure]
  type Width = Width.T
  object Width extends Newtype[Int, Pure]
  type Height = Height.T
  object Height extends Newtype[Int, Pure]
  type Caption = Caption.T
  object Caption extends Newtype[String, Pure]
  type License = License.T
  object License extends Newtype[String, Pure]
  type Latitude = Latitude.T
  object Latitude extends Newtype[Double, Pure]
  type Longitude = Longitude.T
  object Longitude extends Newtype[Double, Pure]
  type At = At.T
  object At extends Newtype[Instant, Pure]:
    def seconds(at: At): At = carry(unwrap(at).truncatedTo(ChronoUnit.SECONDS))
  type Base64 = Base64.T
  object Base64 extends Newtype[String, Pure]
  type Count = Count.T
  object Count extends Newtype[Int, Pure]

  enum Kind derives CanEqual, KindlingsJsonValueCodec, KindlingsSchema:
    @named("figure") case Figure
    @named("photo") case Photo
    @named("map") case Map
    @named("plan") case Plan
    @named("scan") case Scan

    private[assets] def word: String = this match
      case Figure => "figure"
      case Photo  => "photo"
      case Map    => "map"
      case Plan   => "plan"
      case Scan   => "scan"

  def markdown(source: Source, asset: Asset): Markdown =
    val metadata = Vector(
      Some(s"**UID:** ${asset.uid.shown}"),
      Some(s"**Revision:** ${asset.revision.shown}"),
      asset.kind.map(kind => s"**Kind:** ${kind.word}"),
      asset.license.map(license => s"**License:** ${license.shown}"),
      Some(s"**Size:** ${asset.bytes.shown} ${ByteCount.noun(asset.bytes)}"),
      for width <- asset.width; height <- asset.height yield s"**Dimensions:** ${width.shown}×${height.shown}"
    ).flatten
    val location = for lat <- asset.lat; lon <- asset.lon yield s"**Location:** ${lat.shown}, ${lon.shown}"
    val period = for start <- asset.periodStart; end <- asset.periodEnd
    yield s"**Period:** ${Year.span(start = Some(start), end = Some(end))}"
    val provenance = s"_${asset.creator.line(asset.createdAt.map(_.shown))}_"
    val body = (metadata ++ location ++ period :+ provenance).mkString("  \n")
    Markdown.lines(
      Vector(s"# `${source.shown}` / `${asset.name.shown}`", "", body) ++ asset.caption.toVector.flatMap(caption =>
        Vector("", s"> ${caption.shown}")
      )
    )

  final case class Info(
      name: Name,
      mime: Mime,
      bytes: ByteCount,
      sha256: Sha256,
      width: Option[Width],
      height: Option[Height]
  ) derives KindlingsJsonValueCodec,
        KindlingsSchema

  final case class Stored(citekey: Source, stored: Count) derives KindlingsJsonValueCodec, KindlingsSchema

  def markdown(source: Source, assets: Vector[Info]): Markdown =
    Markdown.lines(
      Vector(
        s"### ${assets.size} asset(s) · ${source.shown}",
        "",
        "| name | mime | size | bytes | url |",
        "|---|---|---|---:|---|"
      ) ++ assets.map { asset =>
        val dimensions = (asset.width, asset.height) match
          case (Some(width), Some(height)) => s"${width.shown}×${height.shown}"
          case _                           => "—"
        s"| ${asset.name.shown} | ${asset.mime.shown} | $dimensions | ${asset.bytes.shown} | `/source/${source.shown}/assets/${asset.name.shown}` |"
      }
    )

  object Write:
    import kernel.boundary.json.WireConfig.Strict.given

    final case class Patch(
        revision: Revision,
        kind: Option[Option[Kind]],
        caption: Option[Option[Caption]],
        license: Option[Option[License]],
        lat: Option[Option[Latitude]],
        lon: Option[Option[Longitude]],
        periodStart: Option[Option[Year]],
        periodEnd: Option[Option[Year]]
    ) derives KindlingsJsonValueCodec,
          KindlingsSchema

    final case class Input(
        name: Name,
        mime: Mime,
        base64: Base64,
        width: Option[Width],
        height: Option[Height],
        sha256: Option[Sha256]
    ) derives KindlingsJsonValueCodec,
          KindlingsSchema
