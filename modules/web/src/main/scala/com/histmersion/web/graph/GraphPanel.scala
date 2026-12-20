package com.histmersion
package web.graph

import api.kernel.operation.Permission
import api.kernel.style.{Class, Token}
import api.library.{Citekey, LibraryOperations}
import api.library.citations.{Edge, Graph}
import api.library.sources.Source
import kernel.boundary.dom.DomValue
import kernel.boundary.dom.DomValue.writeProperty
import web.kernel.entitlement.Allowed
import web.kernel.map.{MapColour, ScreenPoint}
import web.kernel.markup.Classes
import web.kernel.request.{Fetcher, Loaded, Request}

import com.raquo.laminar.api.L.*
import org.scalajs.dom.{window, CanvasRenderingContext2D, HTMLCanvasElement, MouseEvent}

import scala.compiletime.asMatchable
import scala.math.{exp, hypot, Pi}

object GraphPanel:
  private def written[T](value: T)(using dom: DomValue[T]): String = dom.write(value)

  def element(citekey: Citekey, transport: Fetcher, open: Citekey => Unit, retitle: Source.Title => Unit)(using
      Allowed[Permission.LibraryRead]
  ): HtmlElement =
    val request = Request.of(LibraryOperations, LibraryOperations.ShowGraph, transport)
    div(
      Classes.of(Class.GraphPanel),
      request.state --> {
        case Loaded.Ready(graph) => graph.nodes.find(_.id == graph.root).flatMap(_.title).foreach(retitle)
        case Loaded.Idle | Loaded.Loading(_) | Loaded.Failed(_) | Loaded.Unreachable(_) | Loaded.Garbled => ()
      },
      child <-- request.state.map {
        case Loaded.Ready(graph)   => shown(graph, open)
        case Loaded.Failed(error)  => p(Classes.of(Class.Status, Class.StatusFailed), written(error.problems.head.text))
        case Loaded.Unreachable(_) => p(Classes.of(Class.Status), "The server does not answer.")
        case Loaded.Garbled => p(Classes.of(Class.Status, Class.StatusFailed), "The server's answer could not be read.")
        case Loaded.Idle | Loaded.Loading(_) => p(Classes.of(Class.Status), "loading graph…")
      },
      onMountCallback(_ => request.run((citekey, None)))
    )

  def legend(graph: Graph): (Vector[Source.Status], Vector[Edge.Kind]) =
    (
      Source.Status.values.toVector.filter(status =>
        graph.nodes.exists(_.status.getOrElse(Source.Status.Unassessed) == status)
      ),
      Edge.Kind.values.toVector.filter(kind => graph.links.exists(_.kind == kind))
    )

  private def shown(graph: Graph, open: Citekey => Unit): HtmlElement =
    if graph.links.isEmpty then p(Classes.of(Class.Status), "no citation edges between stored sources for this source")
    else connected(graph, open)

  private def connected(graph: Graph, open: Citekey => Unit): HtmlElement =
    val hovered: Var[Option[Graph.Node]] = Var(None)
    val (statuses, kinds) = legend(graph)
    div(
      Classes.of(Class.GraphBody),
      div(
        Classes.of(Class.GraphLegend),
        statuses.map(status => swatch(statusLabel(status), statusToken(status))),
        kinds.map(kind => swatch(edgeLabel(kind), edgeToken(kind)))
      ),
      stage(graph, hovered, open),
      p(
        Classes.of(Class.GraphInfo),
        role := "status",
        child.text <-- hovered.signal.map {
          case Some(node) =>
            s"${node.title.fold(written(node.id))(written)}${node.year.fold("")(year => s" ($year)")} · ${statusLabel(node.status.getOrElse(Source.Status.Unassessed))}"
          case None => "hover a node · double-click opens it · drag to move · wheel to zoom"
        }
      ),
      detailsTag(
        summaryTag("Sources in this graph"),
        graph.nodes.map(node =>
          button(
            Classes.of(Class.Btn),
            typ := "button",
            node.title.fold(written(node.id))(written),
            onFocus --> (_ => hovered.set(Some(node))),
            onBlur --> (_ => hovered.set(None)),
            onClick --> (_ => open(node.id))
          )
        )
      )
    )

  private def stage(graph: Graph, hovered: Var[Option[Graph.Node]], open: Citekey => Unit): HtmlElement =
    val simulation: Var[Option[CitationLayout]] = Var(None)
    val dragging: Var[Option[Citekey]] = Var(None)
    val scale: Var[CitationLayout.Value] = Var(CitationLayout.Value(1.0))
    canvasTag(
      Classes.of(Class.GraphCanvas),
      aria.label := "Citation graph",
      inContext { canvas =>
        def local(event: MouseEvent): ScreenPoint =
          val bounds = canvas.ref.getBoundingClientRect()
          ScreenPoint.at(
            x = (event.clientX - bounds.left - bounds.width / 2) / scale.now().number,
            y = (event.clientY - bounds.top - bounds.height / 2) / scale.now().number
          )
        def at(point: ScreenPoint): Option[CitationLayout.Node] = simulation
          .now()
          .toVector
          .flatMap(_.nodes)
          .filter(
            _.at.distance(point) <= CitationLayout.Settings
              .read(canvas.ref)(CitationLayout.Parameter.Radius) * 2 / scale.now().number
          )
          .minByOption(_.at.distance(point))
        Seq(
          onPointerDown --> { event =>
            dragging.set(at(local(event)).map(_.source.id))
            canvas.ref.setPointerCapture(event.pointerId)
          },
          onPointerMove --> { event =>
            val point = local(event)
            dragging.now() match
              case Some(id) => simulation.update(_.map(_.moved(id, point)))
              case None     => hovered.set(at(point).map(_.source))
          },
          onPointerUp --> (_ => dragging.set(None)),
          onPointerCancel --> (_ => dragging.set(None)),
          onPointerLeave --> (_ => hovered.set(None)),
          onDblClick --> (event => at(local(event)).foreach(node => open(node.source.id))),
          onWheel.preventDefault --> { event =>
            val settings = CitationLayout.Settings.read(canvas.ref)
            scale.update(value =>
              CitationLayout.Value.of(
                (value.number * exp(-event.deltaY / settings(CitationLayout.Parameter.WheelScale).max(1)))
                  .max(settings(CitationLayout.Parameter.ZoomMin))
                  .min(settings(CitationLayout.Parameter.ZoomMax))
              )
            )
          },
          simulation.signal.combineWith(scale.signal, hovered.signal) --> { (layout, zoom, selected) =>
            layout.foreach(draw(canvas.ref, _, zoom, selected))
          },
          onMountUnmountCallbackWithState(
            mount =
              _ =>
                val settings = CitationLayout.Settings.read(canvas.ref)
                simulation.set(Some(CitationLayout.start(graph, settings)))
                val frame = Var(0)
                def tick(remaining: Double): Unit =
                  simulation.update(_.map(_.step(settings, dragging.now().toSet)))
                  if remaining > 0 then frame.set(window.requestAnimationFrame(_ => tick(remaining - 1)))
                tick(settings(CitationLayout.Parameter.Ticks))
                frame
            ,
            unmount = (_, frame) => frame.foreach(value => window.cancelAnimationFrame(value.now()))
          )
        )
      }
    )

  private def draw(
      canvas: HTMLCanvasElement,
      layout: CitationLayout,
      zoom: CitationLayout.Value,
      hovered: Option[Graph.Node]
  ): Unit =
    val raw: Any = canvas.getContext("2d")
    raw.asMatchable match
      case context: CanvasRenderingContext2D =>
        val width = canvas.clientWidth.max(1).toDouble
        val height = canvas.clientHeight.max(1).toDouble
        val ratio = window.devicePixelRatio.max(1)
        canvas.width = (width * ratio).toInt
        canvas.height = (height * ratio).toInt
        context.setTransform(ratio, 0, 0, ratio, 0, 0)
        context.clearRect(0, 0, width, height)
        context.translate(width / 2, height / 2)
        context.scale(zoom.number, zoom.number)
        def colour(token: Token): String = MapColour.of(token, canvas).css
        val settings = CitationLayout.Settings.read(canvas)
        val radius = settings(CitationLayout.Parameter.Radius)
        layout.links.foreach { link =>
          for
            from <- layout.nodes.find(_.source.id == link.source)
            to <- layout.nodes.find(_.source.id == link.target)
          do
            context.strokeStyle = colour(edgeToken(link.kind))
            context.beginPath()
            context.moveTo(from.at.x.number, from.at.y.number)
            context.lineTo(to.at.x.number, to.at.y.number)
            context.stroke()
            val distance = hypot(to.at.x.number - from.at.x.number, to.at.y.number - from.at.y.number).max(1)
            val dx = (to.at.x.number - from.at.x.number) / distance
            val dy = (to.at.y.number - from.at.y.number) / distance
            val tipX = to.at.x.number - dx * (radius + 1)
            val tipY = to.at.y.number - dy * (radius + 1)
            context.beginPath()
            context.moveTo(tipX, tipY)
            context.lineTo(tipX - dx * radius - dy * radius / 2, tipY - dy * radius + dx * radius / 2)
            context.lineTo(tipX - dx * radius + dy * radius / 2, tipY - dy * radius - dx * radius / 2)
            context.closePath()
            context.fillStyle = colour(edgeToken(link.kind))
            context.fill()
        }
        layout.nodes.foreach { node =>
          context.beginPath()
          context.arc(
            node.at.x.number,
            node.at.y.number,
            if node.source.id == layout.root then settings(CitationLayout.Parameter.RootRadius) else radius,
            0,
            2 * Pi
          )
          context.fillStyle = colour(statusToken(node.source.status.getOrElse(Source.Status.Unassessed)))
          context.fill()
          if hovered.exists(_.id == node.source.id) then
            context.strokeStyle = colour(Token.Accent)
            context.stroke()
          context.font = window.getComputedStyle(canvas).font
          context.textAlign = "center"
          context.fillStyle = colour(Token.Ink)
          context.fillText(
            node.source.title
              .fold(written(node.source.id))(written)
              .take(settings(CitationLayout.Parameter.LabelLimit).toInt),
            node.at.x.number,
            node.at.y.number + radius + settings(CitationLayout.Parameter.LabelOffset)
          )
        }
      case _ => ()

  private def swatch(label: String, token: Token): HtmlElement =
    span(
      Classes.of(Class.GraphLegendItem),
      span(
        Classes.of(Class.GraphSwatch),
        onMountCallback(context =>
          context.thisNode.ref.writeProperty(s"--${Token.GraphColor.name}", MapColour.of(token, context.thisNode.ref))
        )
      ),
      label
    )

  private def edgeToken(kind: Edge.Kind): Token = kind match
    case Edge.Kind.References      => Token.EdgeReferences
    case Edge.Kind.Challenges      => Token.EdgeChallenges
    case Edge.Kind.Refutes         => Token.EdgeRefutes
    case Edge.Kind.Updates         => Token.EdgeUpdates
    case Edge.Kind.SupersededBy    => Token.EdgeSupersededBy
    case Edge.Kind.Supersedes      => Token.EdgeSupersedes
    case Edge.Kind.Confirms        => Token.EdgeConfirms
    case Edge.Kind.Cites           => Token.EdgeCites
    case Edge.Kind.FoundationalFor => Token.EdgeFoundationalFor
    case Edge.Kind.CompilationOf   => Token.EdgeCompilationOf
    case Edge.Kind.ReviewOf        => Token.EdgeReviewOf
    case Edge.Kind.Verifies        => Token.EdgeVerifies

  private def statusLabel(status: Source.Status): String = status match
    case Source.Status.Unassessed   => "Unassessed"
    case Source.Status.Foundational => "Foundational"
    case Source.Status.Current      => "Current"
    case Source.Status.Contested    => "Contested"
    case Source.Status.Superseded   => "Superseded"
    case Source.Status.Debunked     => "Debunked"
    case Source.Status.Retracted    => "Retracted"

  private def edgeLabel(kind: Edge.Kind): String = kind match
    case Edge.Kind.References      => "References"
    case Edge.Kind.Challenges      => "Challenges"
    case Edge.Kind.Refutes         => "Refutes"
    case Edge.Kind.Updates         => "Updates"
    case Edge.Kind.SupersededBy    => "Superseded by"
    case Edge.Kind.Supersedes      => "Supersedes"
    case Edge.Kind.Confirms        => "Confirms"
    case Edge.Kind.Cites           => "Cites"
    case Edge.Kind.FoundationalFor => "Foundational for"
    case Edge.Kind.CompilationOf   => "Compilation of"
    case Edge.Kind.ReviewOf        => "Review of"
    case Edge.Kind.Verifies        => "Verifies"

  private def statusToken(status: Source.Status): Token = status match
    case Source.Status.Unassessed   => Token.StatusUnassessed
    case Source.Status.Foundational => Token.StatusFoundational
    case Source.Status.Current      => Token.StatusCurrent
    case Source.Status.Contested    => Token.StatusContested
    case Source.Status.Superseded   => Token.StatusSuperseded
    case Source.Status.Debunked     => Token.StatusDebunked
    case Source.Status.Retracted    => Token.StatusRetracted
