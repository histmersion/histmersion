package com.histmersion
package web.explore

import api.kernel.style.{Class, Token}
import api.library.findings.Finding
import kernel.boundary.dom.DomValue.writeProperty
import web.kernel.map.MapColour
import web.kernel.markup.Classes

import com.raquo.laminar.api.L.*

object MapKey:
  def counts(points: Vector[MapPoints]): Map[PointLayers.Kind, MapPoints.Count] =
    PointLayers.Kind.values.map(kind => kind -> MapPoints.Count.of(points.filter(_.kind == kind))).toMap

  enum Badge derives CanEqual:
    case Diamond, Circle, Square, Photo, Region, Bubble, EventBubble, MixedBubble

  final case class Entry(badge: Badge, glyph: Option[MarkerGlyph], label: String) derives CanEqual

  final case class Group(title: String, entries: Vector[Entry]) derives CanEqual

  def rampSteps: Int = 10

  def shapes: Group = Group(
    "shapes",
    Vector(
      Entry(Badge.Diamond, Some(MarkerGlyph.FileText), "a finding (a source’s claim)"),
      Entry(Badge.Circle, Some(MarkerGlyph.Site), "a site"),
      Entry(Badge.Square, Some(MarkerGlyph.CircleDot), "an event"),
      Entry(Badge.Photo, Some(MarkerGlyph.Image), "a picture"),
      Entry(Badge.Region, None, "a region or polity (its boundary)"),
      Entry(Badge.Bubble, None, "several nearby (click to list)"),
      Entry(Badge.EventBubble, None, "several events nearby"),
      Entry(Badge.MixedBubble, None, "several nearby, events among them")
    )
  )

  def sourceKinds: Group = Group(
    "findings, by source",
    Vector("book", "chapter", "paper", "thesis", "dataset", "unknown").map { kind =>
      Entry(
        Badge.Diamond,
        Some(MarkerGlyph.sourceKind(Some(kind))),
        if kind == "unknown" then "source of unknown kind" else kind
      )
    }
  )

  def events: Vector[Group] =
    EventKind.Group.values.toVector.map(group =>
      Group(
        s"${group.wire} events",
        EventKind.values.toVector
          .filter(_.group == group)
          .map(kind => Entry(Badge.Square, Some(kind.glyph), kind.label))
      )
    ) :+ Group(
      "",
      Vector(
        Entry(Badge.Square, None, "attested by a source"),
        Entry(Badge.Square, None, "catalogue only (a lead)")
      )
    )

  def sites: Group = Group(
    "sites",
    SiteKind.values.toVector.map(kind => Entry(Badge.Circle, Some(kind.glyph), kind.label)) :+
      Entry(Badge.Circle, Some(MarkerGlyph.Unknown), "site of unknown type")
  )

  def groups(layers: PointLayers): Vector[Group] =
    Vector(shapes, sourceKinds) ++
      Option.when(layers.visible(PointLayers.Kind.Events))(events).toVector.flatten ++
      Option.when(layers.visible(PointLayers.Kind.Sites))(sites)

  def undatedShown(layers: PointLayers, view: PointLayers.View): Boolean =
    Vector(PointLayers.Kind.Sites, PointLayers.Kind.Events).exists(kind => layers.undatedShown(kind, view))

  def levels: Vector[(Finding.Confidence, Token)] = Vector(
    Finding.Confidence.High -> Token.ConfHigh,
    Finding.Confidence.Medium -> Token.ConfMedium,
    Finding.Confidence.Low -> Token.ConfLow,
    Finding.Confidence.Contested -> Token.ConfContested
  )

  def element(
      layers: Signal[PointLayers],
      period: Signal[Regions],
      view: Signal[PointLayers.View]
  ): HtmlElement =
    val open = Var(false)
    div(
      Classes.of(Class.MapLegend),
      Classes.when(open.signal, Class.IsOpen),
      button(
        typ := "button",
        Classes.of(Class.Btn, Class.BtnSm, Class.MapLegendToggle),
        aria.label := "map legend",
        aria.expanded <-- open.signal,
        aria.controls := "map-legend-body",
        ramp(Class.MapRampMini),
        span("legend"),
        onClick --> (_ => open.update(!_))
      ),
      div(
        idAttr := "map-legend-body",
        Classes.of(Class.MapLegendBody),
        ramp(Class.MapRamp),
        div(
          Classes.of(Class.MapRampLabels),
          span(child.text <-- period.map(_.from.reckoned)),
          span(Classes.of(Class.MapRampMid), "older ← → newer"),
          span(child.text <-- period.map(_.to.reckoned))
        ),
        div(
          Classes.of(Class.MapLegendConfidence),
          span(Classes.of(Class.MapConfLabel), "certainty"),
          levels.map((level, token) => pip(token, Certainty.wire(level), Seq.empty)),
          span(Classes.of(Class.MapConfRange), "high → contested"),
          pip(Token.ConfUnstated, "not stated", Seq(Class.IsUnstated)),
          span(Classes.of(Class.MapConfRange), "not stated")
        ),
        child <-- layers.combineWith(view).map((shown, seen) => undatedShown(shown, seen)).distinct.map { on =>
          if on then
            div(
              Classes.of(Class.MapLegendUndated),
              badge(Badge.Circle, None, Seq(Class.IsUndated)),
              span("date unknown (dashed outline)")
            )
          else emptyNode
        },
        detailsTag(
          Classes.of(Class.MapKey),
          summaryTag("key"),
          children <-- layers.map(groups).distinct.map(_.map(group))
        )
      )
    )

  private def ramp(size: Class): HtmlElement =
    span(
      Classes.of(size),
      aria.hidden := true,
      (0 until rampSteps).map { step =>
        i(onMountCallback { context =>
          val stops = PeriodRamp.read(PeriodRamp.tokens.map(token => MapColour.of(token, context.thisNode.ref).css))
          stops
            .at(step.toDouble / (rampSteps - 1))
            .foreach(colour => context.thisNode.ref.writeProperty(s"--${Token.LegendSwatch.name}", colour))
        })
      }
    )

  private def pip(token: Token, name: String, extra: Seq[Class]): HtmlElement =
    i(
      Classes.of(extra*),
      title := name,
      onMountCallback(context =>
        context.thisNode.ref.writeProperty(s"--${Token.LegendSwatch.name}", MapColour.of(token, context.thisNode.ref))
      )
    )

  private def group(shown: Group): HtmlElement =
    div(
      Classes.of(Class.MapKeyGroup),
      if shown.title.isEmpty then emptyNode else div(Classes.of(Class.MapKeyTitle), shown.title),
      ul(
        Classes.of(Class.MapKeyList),
        shown.entries.map(entry => li(badge(entry.badge, entry.glyph, Seq.empty), span(entry.label)))
      )
    )

  private[explore] def badge(shape: Badge, glyph: Option[MarkerGlyph], extra: Seq[Class]): SvgElement =
    svg.svg(
      Classes.drawn((Class.MapKeyBadge +: extra)*),
      svg.viewBox := "0 0 24 24",
      aria.hidden := true,
      outline(shape),
      glyph.toSeq.map(drawn =>
        svg.g(
          Classes.drawn(Class.MapKeyGlyph),
          svg.transform := "translate(5.5 5.5) scale(0.54)",
          drawn.paths.map(path => svg.path(svg.d := path))
        )
      ),
      count(shape)
    )

  private def outline(shape: Badge): Seq[SvgElement] = shape match
    case Badge.Diamond =>
      Seq(svg.polygon(Classes.drawn(Class.MapKeyShape), svg.points := "12,1.5 22.5,12 12,22.5 1.5,12"))
    case Badge.Circle => Seq(svg.circle(Classes.drawn(Class.MapKeyShape), svg.cx := "12", svg.cy := "12", svg.r := "9"))
    case Badge.Square =>
      Seq(
        svg.rect(
          Classes.drawn(Class.MapKeyShape),
          svg.x := "3",
          svg.y := "3",
          svg.width := "18",
          svg.height := "18",
          svg.rx := "2"
        )
      )
    case Badge.Photo =>
      Seq(
        svg.rect(
          Classes.drawn(Class.MapKeyShape),
          svg.x := "1.5",
          svg.y := "4.5",
          svg.width := "21",
          svg.height := "15",
          svg.rx := "1.5"
        )
      )
    case Badge.Region => Seq(svg.path(Classes.drawn(Class.MapKeyRegion), svg.d := "M3 8l6-4 9 2 3 8-6 7-9-2z"))
    case Badge.Bubble =>
      Seq(
        svg.circle(Classes.drawn(Class.MapKeyShape, Class.MapKeyBubble), svg.cx := "12", svg.cy := "12", svg.r := "10")
      )
    case Badge.EventBubble =>
      Seq(
        svg.rect(
          Classes.drawn(Class.MapKeyShape, Class.MapKeyBubble),
          svg.x := "2",
          svg.y := "2",
          svg.width := "20",
          svg.height := "20",
          svg.rx := "3"
        )
      )
    case Badge.MixedBubble =>
      Seq(
        svg.circle(Classes.drawn(Class.MapKeyShape, Class.MapKeyBubble), svg.cx := "12", svg.cy := "12", svg.r := "10"),
        svg.rect(
          Classes.drawn(Class.MapKeyTab),
          svg.x := "17",
          svg.y := "1",
          svg.width := "6",
          svg.height := "6",
          svg.rx := "1.5"
        )
      )

  private def count(shape: Badge): Seq[SvgElement] = shape match
    case Badge.Bubble | Badge.EventBubble | Badge.MixedBubble =>
      Seq(svg.text(Classes.drawn(Class.MapKeyCount), svg.x := "12", svg.y := "16", svg.textAnchor := "middle", "5"))
    case Badge.Diamond | Badge.Circle | Badge.Square | Badge.Photo | Badge.Region => Seq.empty
