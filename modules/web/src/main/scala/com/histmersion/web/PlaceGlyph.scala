package com.histmersion
package web

import com.histmersion.web.map.*
import com.histmersion.web.ui.Layout
import com.histmersion.api.catalogue.Place
import io.github.iltotore.iron.constraint.any.Pure
import com.histmersion.api.UiLabels
import com.histmersion.api.Geo
import com.histmersion.api.Html
import com.histmersion.api.Html.html as markup
import com.histmersion.lint.{tolerated, LintRule}

enum PlaceGlyph derives CanEqual:
  case Area, Label, Dot

object PlaceGlyph:
  type GeometryType = GeometryType.T
  object GeometryType extends Newtype[String, Pure]
  enum LabelHidden derives CanEqual:
    case Hidden, Shown
  object LabelHidden:
    extension (labelHidden: LabelHidden) def hidden: Boolean = labelHidden == Hidden
  type ZoomLevel = ZoomLevel.T
  object ZoomLevel extends Newtype[Int, Pure]

  @tolerated(LintRule.G44, "pending G44 (raw value only in the newtype's companion or at a lifted boundary)")
  def of(kind: Place.Summary.Kind, geometryType: GeometryType): PlaceGlyph =
    val point = geometryType.value == "Point" || geometryType.value == "MultiPoint"
    if !point then Area
    else if Place.Shape.isArea(kind) || Place.Shape.isPeople(kind) then Label
    else Dot

  val NoBoundary: Place.Card.Note = Place.Card.Note("no boundary yet")

  val People: Place.Card.Note = Place.Card.Note("people")

  @tolerated(LintRule.G44, "pending G44 (raw value only in the newtype's companion or at a lifted boundary)")
  def labelHtml(
      label: UiLabels.Text,
      kind: Place.Summary.Kind = Place.Summary.Kind(Place.Kind.Region),
      hidden: LabelHidden = LabelHidden.Shown
  ): Html =
    val (note, title) =
      if Place.Shape.isPeople(kind) then (People, Place.Shape.PeopleNote) else (NoBoundary, Place.Shape.NoBoundaryNote)
    val cls = if hidden.hidden then "hd-area-point is-culled" else "hd-area-point"
    markup"""<span class="$cls" title="$label — $title">""" ++
      markup"""<span class="hd-area-point-name">$label</span>""" ++
      markup"""<span class="hd-area-point-note">$note</span></span>"""

  @tolerated(LintRule.G44, "pending G44 (raw value only in the newtype's companion or at a lifted boundary)")
  def far(zoom: ZoomLevel): Boolean = zoom.value < Layout.areaLabelMinZoom.value

  @tolerated(LintRule.G44, "pending G44 (raw value only in the newtype's companion or at a lifted boundary)")
  def labelMarker(
      lat: Geo.Latitude,
      lon: Geo.Longitude,
      label: UiLabels.Text,
      kind: Place.Summary.Kind = Place.Summary.Kind(Place.Kind.Region),
      wrapClass: String = "hd-area-point-wrap",
      hidden: LabelHidden = LabelHidden.Shown
  ): DomMarker =
    new DomMarker(lat, lon, DomMarker.element(wrapClass, labelHtml(label, kind, hidden)))

  @tolerated(LintRule.G44, "pending G44 (raw value only in the newtype's companion or at a lifted boundary)")
  def followZoom(map: MapSurface): Unit =
    def sync(): Unit = map.container.classList.toggle("map-far", far(ZoomLevel(math.round(map.zoom.value).toInt)))
    sync()
    val _ = map.on(MapEventKind.ZoomEnd)(_ => sync())
