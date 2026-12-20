package com.histmersion
package web.explore

import api.kernel.style.Class
import kernel.boundary.dom.DomValue
import web.kernel.markup.Classes

import com.raquo.laminar.api.L.*

object MapKey:
  def counts(points: Vector[MapPoints]): Map[PointLayers.Kind, MapPoints.Count] =
    PointLayers.Kind.values.map(kind => kind -> MapPoints.Count.of(points.filter(_.kind == kind))).toMap

  def element(layers: Signal[PointLayers], points: Signal[Vector[MapPoints]]): HtmlElement =
    detailsTag(
      Classes.of(Class.MapKey),
      summaryTag("Key"),
      children <-- layers.combineWith(points).map { (shown, drawn) =>
        val totals = counts(drawn)
        PointLayers.Kind.values.toVector
          .filter(shown.visible)
          .map(kind =>
            p(
              s"${kind.shape} ${kind.label}: ${summon[DomValue[MapPoints.Count]].write(totals.getOrElse(kind, MapPoints.Count.zero))}"
            )
          )
      },
      p("◆ a finding (a source’s claim) · ● a site · ■ an event · ▲ a picture"),
      p("A bubble groups nearby points. Activate it to spread them apart. Activate a dense tile to zoom in."),
      p("Only dated evidence overlapping this period is drawn."),
      p("Event tier: attested by a source, or catalogue only (a lead)."),
      p("Finding source kinds: book, chapter, paper, thesis, dataset, unknown.")
    )
