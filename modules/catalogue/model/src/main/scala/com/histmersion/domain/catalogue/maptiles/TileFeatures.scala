package com.histmersion
package domain.catalogue.maptiles

import domain.kernel.time.Year
import kernel.Newtype

import io.github.iltotore.iron.constraint.any.Pure

final case class TileFeatures(points: Vector[TileFeatures.Point])

object TileFeatures:
  final case class Point(x: X, y: Y, properties: Vector[(Key, Value)])

  type X = X.T
  object X extends Newtype[Int, Pure]:
    private[catalogue] def lifted(raw: Int): X = carry(raw)
    private[catalogue] def rawOf(value: X): Int = unwrap(value)

  type Y = Y.T
  object Y extends Newtype[Int, Pure]:
    private[catalogue] def lifted(raw: Int): Y = carry(raw)
    private[catalogue] def rawOf(value: Y): Int = unwrap(value)

  type Text = Text.T
  object Text extends Newtype[String, Pure]:
    private[catalogue] def lifted(raw: String): Text = carry(raw)
    private[catalogue] def rawOf(value: Text): String = unwrap(value)

  type Whole = Whole.T
  object Whole extends Newtype[Long, Pure]:
    private[catalogue] def lifted(raw: Long): Whole = carry(raw)
    private[catalogue] def rawOf(value: Whole): Long = unwrap(value)

  type Real = Real.T
  object Real extends Newtype[Double, Pure]:
    def middle(start: Option[Year], end: Option[Year]): Option[Real] =
      start.zip(end).map((lo, hi) => carry((lo.rawValue.toDouble + hi.rawValue.toDouble) / 2))

    private[catalogue] def lifted(raw: Double): Real = carry(raw)
    private[catalogue] def rawOf(value: Real): Double = unwrap(value)

  enum Value derives CanEqual:
    case Text(value: TileFeatures.Text)
    case Whole(value: TileFeatures.Whole)
    case Real(value: TileFeatures.Real)

  enum Key derives CanEqual:
    case Zoom, Key, Id, Label, Kind, SiteType, Basis, PeriodStart, PeriodEnd, Undated, Count
    case MidLo, MidHi, West, South, East, North, Scale, Historicity, NotBefore, BeginBy, EndFrom, NotAfter
    case Anchor, PlaceId, PlaceLabel, ParentId, Tier, Size, Precision, Dating
    case Citekey, AssetName, Caption, Uid, Provider, License, Credit, ThumbUrl, SourceUrl, LicenseUrl, Author

    private[catalogue] def wire: String = this match
      case Zoom                 => "z"
      case TileFeatures.Key.Key => "k"
      case Id                   => "id"
      case Label                => "label"
      case Kind                 => "kind"
      case SiteType             => "siteType"
      case Basis                => "basis"
      case PeriodStart          => "periodStart"
      case PeriodEnd            => "periodEnd"
      case Undated              => "u"
      case Count                => "n"
      case MidLo                => "lo"
      case MidHi                => "hi"
      case West                 => "w"
      case South                => "s"
      case East                 => "e"
      case North                => "nn"
      case Scale                => "scale"
      case Historicity          => "historicity"
      case NotBefore            => "notBefore"
      case BeginBy              => "beginBy"
      case EndFrom              => "endFrom"
      case NotAfter             => "notAfter"
      case Anchor               => "anchor"
      case PlaceId              => "placeId"
      case PlaceLabel           => "placeLabel"
      case ParentId             => "parentId"
      case Tier                 => "tier"
      case Size                 => "size"
      case Precision            => "precision"
      case Dating               => "dating"
      case Citekey              => "citekey"
      case AssetName            => "assetName"
      case Caption              => "caption"
      case Uid                  => "uid"
      case Provider             => "provider"
      case License              => "license"
      case Credit               => "credit"
      case ThumbUrl             => "thumbUrl"
      case SourceUrl            => "sourceUrl"
      case LicenseUrl           => "licenseUrl"
      case Author               => "author"

  private[catalogue] def text(key: Key, value: String): (Key, Value) = key -> Value.Text(Text.lifted(value))
  private[catalogue] def whole(key: Key, value: Long): (Key, Value) = key -> Value.Whole(Whole.lifted(value))
  private[catalogue] def real(key: Key, value: Double): (Key, Value) = key -> Value.Real(Real.lifted(value))
