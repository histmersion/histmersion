package com.histmersion
package domain.catalogue.maptiles

import hearth.kindlings.optics.syntax.*
import com.histmersion.lint.{tolerated, LintRule}
import com.histmersion.api.catalogue.{EventGeo, SiteTile, TileProps as P}

/** A layer's tile features, from its cells and the records of its items, under the property names the map reads
  * ([[com.histmersion.api.catalogue.TileProps]]). Pure.
  */
@tolerated(LintRule.Layer, "pending G7 (separate types per layer)")
object TileFeatures:

  @tolerated(LintRule.G44, "pending G44 (raw value only in the newtype's companion or at a lifted boundary)")
  def text(k: String, v: String): Seq[(TilePoint.PropKey, TileValue)] = Seq(
    prop(k, TileValue.Text(TileValue.Text.Value(v)))
  )

  @tolerated(LintRule.G44, "pending G44 (raw value only in the newtype's companion or at a lifted boundary)")
  def text(k: String, v: Option[String]): Seq[(TilePoint.PropKey, TileValue)] =
    v.toSeq.map(s => prop(k, TileValue.Text(TileValue.Text.Value(s))))

  @tolerated(LintRule.G44, "pending G44 (raw value only in the newtype's companion or at a lifted boundary)")
  private def prop(k: String, v: TileValue): (TilePoint.PropKey, TileValue) = TilePoint.PropKey(k) -> v

  @tolerated(LintRule.G44, "pending G44 (raw value only in the newtype's companion or at a lifted boundary)")
  private def real(k: String, v: Double): (TilePoint.PropKey, TileValue) =
    prop(k, TileValue.Real(TileValue.Real.Value(v)))

  def whole(k: String, v: Option[TileValue.Whole.Value]): Seq[(TilePoint.PropKey, TileValue)] =
    v.toSeq.map(n => prop(k, TileValue.Whole(n)))

  extension (c: TileCell)
    @tolerated(LintRule.G44, "pending G44 (raw value only in the newtype's companion or at a lifted boundary)")
    private def undatedProps: Seq[(TilePoint.PropKey, TileValue)] =
      Option
        .when(c.undated.value > 0)(prop(P.Undated, TileValue.Whole(TileValue.Whole.Value(c.undated.value.toLong))))
        .toSeq

  extension (c: TileCell)
    @tolerated(LintRule.G44, "pending G44 (raw value only in the newtype's companion or at a lifted boundary)")
    @tolerated(LintRule.G44PlainDef, "pending G1 (the parameter takes the newtype, not its raw value)")
    def cell: TilePoint =
      TilePoint(
        c.x,
        c.y,
        text(P.Key, c.key.value) ++ Seq(
          prop(P.Count, TileValue.Whole(TileValue.Whole.Value(c.n.value.toLong)))
        ) ++ c.undatedProps ++
          c.midLo.toSeq.map(v => real(P.MidLo, v.value)) ++ c.midHi.toSeq.map(v => real(P.MidHi, v.value)) ++
          Seq(
            real(P.West, c.west.value),
            real(P.South, c.south.value),
            real(P.East, c.east.value),
            real(P.North, c.north.value)
          )
      )

  extension (c: TileCell)
    @tolerated(LintRule.G44, "pending G44 (raw value only in the newtype's companion or at a lifted boundary)")
    @tolerated(LintRule.G44PlainDef, "pending G1 (the parameter takes the newtype, not its raw value)")
    def site(s: SiteTile): TilePoint =
      TilePoint(
        c.x,
        c.y,
        text(P.Key, c.key.value) ++ text(P.Id, s.id.value) ++ text(P.Label, s.label.value) ++ text(
          P.Kind,
          s.kind.value
        ) ++
          text(P.SiteType, s.siteType.map(_.value)) ++ text(P.Basis, s.basis.value) ++ whole(
            P.PeriodStart,
            s.periodStart.map(y => TileValue.Whole.Value(y.value))
          ) ++ whole(
            P.PeriodEnd,
            s.periodEnd.map(y => TileValue.Whole.Value(y.value))
          ) ++
          c.undatedProps
      )

  extension (c: TileCell)
    @tolerated(LintRule.G44, "pending G44 (raw value only in the newtype's companion or at a lifted boundary)")
    @tolerated(LintRule.G44PlainDef, "pending G1 (the parameter takes the newtype, not its raw value)")
    def event(e: EventGeo): TilePoint =
      TilePoint(
        c.x,
        c.y,
        text(P.Key, c.key.value) ++ text(P.Id, e.id.value) ++ text(P.Label, e.label.value) ++ text(
          P.Kind,
          e.kind.value
        ) ++
          text(P.Scale, e.scale.value) ++ text(P.Historicity, e.historicity.value) ++ whole(
            P.NotBefore,
            e.timeSpan.notBefore.map(y => TileValue.Whole.Value(y.value))
          ) ++
          whole(P.BeginBy, e.timeSpan.beginBy.map(y => TileValue.Whole.Value(y.value))) ++ whole(
            P.EndFrom,
            e.timeSpan.endFrom.map(y => TileValue.Whole.Value(y.value))
          ) ++ whole(
            P.NotAfter,
            e.timeSpan.notAfter.map(y => TileValue.Whole.Value(y.value))
          ) ++
          text(P.Anchor, e.anchor.value) ++ text(P.PlaceId, e.placeId.map(_.value.toString)) ++ text(
            P.PlaceLabel,
            e.placeLabel.map(_.value)
          ) ++ text(
            P.ParentId,
            e.parentId.map(_.value)
          ) ++
          text(P.Tier, e.tier.value) ++ text(P.Size, e.size.map(_.value)) ++ text(
            P.Precision,
            e.precision.value
          ) ++ text(
            P.Dating,
            e.dating.map(_.value)
          ) ++
          c.undatedProps
      )

  extension (cells: Seq[TileCell])
    @tolerated(LintRule.G44, "pending G44 (raw value only in the newtype's companion or at a lifted boundary)")
    def features[A](
        zoom: TileCoord.Z,
        record: TileCell.Key => Option[A],
        feature: (TileCell, A) => TilePoint
    ): Seq[TilePoint] =
      val z = prop(P.Zoom, TileValue.Whole(TileValue.Whole.Value(zoom.value.toLong)))
      cells
        .flatMap(c => if c.isItem then record(c.key).map(feature(c, _)) else Some(c.cell))
        .map(p => p.modify(_.props).setTo(z +: p.props))
