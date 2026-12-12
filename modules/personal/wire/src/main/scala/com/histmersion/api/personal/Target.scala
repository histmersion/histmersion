package com.histmersion.api.personal

import com.histmersion.api.kernel.WireConfig.given
import com.histmersion.api.kernel.time.Year
import com.histmersion.kernel.Newtype
import com.histmersion.kernel.boundary.json.NewtypeJson.given
import hearth.kindlings.jsoniterderivation.KindlingsJsonValueCodec
import hearth.kindlings.jsoniterderivation.annotations.named
import hearth.kindlings.tapirschemaderivation.KindlingsSchema
import io.github.iltotore.iron.constraint.any.Pure

final case class Target(
    kind: Target.Kind,
    id: Option[Target.Key],
    lat: Option[Target.Latitude],
    lon: Option[Target.Longitude],
    zoom: Option[Target.Zoom],
    from: Option[Year],
    to: Option[Year],
    view: Option[Target.State]
) derives KindlingsJsonValueCodec,
      KindlingsSchema

object Target:
  enum Kind derives CanEqual, KindlingsJsonValueCodec, KindlingsSchema:
    @named("source") case Source
    @named("article") case Article
    @named("event") case Event
    @named("place") case Place
    @named("picture") case Picture
    @named("goal") case Goal
    @named("view") case View
    @named("point") case Point
    @named("period") case Period

  type Key = Key.T
  object Key extends Newtype[String, Pure]

  type Latitude = Latitude.T
  object Latitude extends Newtype[Double, Pure]:
    extension (latitude: Latitude)
      private[personal] def degrees: String = hemisphere(unwrap(latitude), positive = "N", negative = "S")

  type Longitude = Longitude.T
  object Longitude extends Newtype[Double, Pure]:
    extension (longitude: Longitude)
      private[personal] def degrees: String = hemisphere(unwrap(longitude), positive = "E", negative = "W")

  type Zoom = Zoom.T
  object Zoom extends Newtype[Double, Pure]:
    extension (zoom: Zoom)
      private[personal] def rounded: String =
        BigDecimal(unwrap(zoom))
          .setScale(1, BigDecimal.RoundingMode.HALF_UP)
          .bigDecimal
          .stripTrailingZeros
          .toPlainString

  private def hemisphere(signed: Double, positive: String, negative: String): String =
    val magnitude = BigDecimal(signed.abs).setScale(2, BigDecimal.RoundingMode.HALF_UP).bigDecimal.toPlainString
    s"$magnitude° ${if signed >= 0 then positive else negative}"

  type State = State.T
  object State extends Newtype[String, Pure]

  type Title = Title.T
  object Title extends Newtype[String, Pure]
