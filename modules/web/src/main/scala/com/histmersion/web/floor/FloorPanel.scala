package com.histmersion
package web.floor

import api.automation.floor.{FloorOperations, FloorView}
import api.kernel.operation.Permission
import api.kernel.problem.Problem
import api.kernel.style.{Class, Token}
import api.settings.instance.UiConfig
import kernel.Newtype
import kernel.boundary.dom.DomValue
import kernel.boundary.dom.DomValue.writeProperty
import web.explore.Delay
import web.explore.results.Sidebar
import web.kernel.entitlement.{Allowed, Entitlements}
import web.kernel.map.SystemMotion
import web.kernel.markup.Classes
import web.kernel.request.{Fetcher, Loaded, Request}

import com.raquo.laminar.api.L.*
import io.github.iltotore.iron.constraint.any.Pure
import org.scalajs.dom.{
  document,
  window,
  CanvasRenderingContext2D,
  Element,
  HTMLCanvasElement,
  HTMLElement,
  KeyboardEvent,
  MouseEvent,
  ResizeObserver,
  VisibilityState
}

import scala.compiletime.asMatchable
import scala.math.{abs, exp}

final class FloorPanel(open: FloorView.Opens => Unit, transport: Fetcher, settings: UiConfig):
  def element(held: Entitlements): HtmlElement =
    held.allowed[Permission.ResearchRead].fold(Sidebar.refused) { allowed =>
      given Allowed[Permission.ResearchRead] = allowed
      val request = Request.of(FloorOperations, FloorOperations.ShowFloor, transport)
      val floor: Signal[Option[FloorView]] = request.state.map(_.shown)
      val tabled = Var(false)
      div(
        Classes.of(Class.FloorPanel),
        div(
          Classes.of(Class.Toolbar),
          role := "toolbar",
          aria.label := "Floor view",
          div(
            Classes.of(Class.BtnGroup),
            button(
              Classes.of(Class.Btn, Class.BtnSm, Class.BtnToggle),
              typ := "button",
              aria.pressed <-- tabled.signal.map(_.toString),
              Classes.when(tabled.signal, Class.IsCurrent),
              child.text <-- tabled.signal.map(shown => if shown then "Hide the table" else "Show as table"),
              onClick --> (_ => tabled.update(!_))
            )
          ),
          FloorPanel.legend
        ),
        p(Classes.of(Class.Status), child.text <-- request.state.map(FloorPanel.statusLine)),
        stage(floor),
        div(
          Classes.of(Class.FloorTable),
          Classes.when(tabled.signal.map(!_), Class.SrOnly),
          child <-- floor.map(_.fold(emptyNode)(FloorPanel.tabulated))
        ),
        Delay.ticking(Delay.configured(settings.jobPollMs)) --> { _ =>
          if document.visibilityState == VisibilityState.visible then request.run(())
        },
        onMountCallback(_ => request.run(()))
      )
    }

  private def stage(floor: Signal[Option[FloorView]]): HtmlElement =
    val shape: Signal[Option[FloorLayout.Shape]] =
      floor.map(_.map(view => FloorLayout.shape(view.nodes, view.lines))).distinct
    val layout: Signal[Option[FloorLayout]] = shape.map(_.map(FloorLayout.of))
    val current: Var[Option[FloorLayout.Stop]] = Var(None)
    val camera: Var[Option[FloorPainter.Camera]] = Var(None)
    val size: Var[(Double, Double)] = Var((0.0, 0.0))
    val phase: Var[Option[Double]] = Var(None)
    val dragging: Var[Option[(Double, Double)]] = Var(None)
    div(
      Classes.of(Class.FloorStage),
      canvasTag(
        Classes.of(Class.FloorCanvas),
        aria.hidden := true,
        inContext { canvas =>
          def iso: FloorLayout.Iso =
            val cell = FloorPanel.setting(canvas.ref, Token.FloorCell).getOrElse(FloorArt.baseCell)
            FloorLayout.Iso(cell = cell, height = cell / 2)
          def most: Double = FloorPanel.setting(canvas.ref, Token.FloorZoomMax).getOrElse(1.5)
          def fitted(found: FloorLayout): Unit =
            val (width, height) = size.now()
            if width > 0 && height > 0 then
              camera.set(Some(FloorPainter.Camera.fitted(found.bounds, iso, (width, height), most)))
          def local(event: MouseEvent): (Double, Double) =
            val bounds = canvas.ref.getBoundingClientRect()
            (event.clientX - bounds.left, event.clientY - bounds.top)
          def hit(view: FloorView, found: FloorLayout, at: (Double, Double)): Option[FloorLayout.Stop] =
            camera.now().flatMap { seen =>
              val painter = FloorPainter(FloorPainter.read(canvas.ref), iso, seen)
              val (x, y) = at
              found.cells
                .filter(placed => view.nodes.exists(_.id == placed.id))
                .map { placed =>
                  val (cx, cy) = painter.world(FloorArt.p((placed.cell.i, placed.cell.j, 0)))
                  (placed.id, abs(x - cx) / (iso.cell / 2 * seen.zoom) + abs(y - cy) / (iso.cell / 4 * seen.zoom))
                }
                .filter(_._2 <= 1.2)
                .minByOption(_._2)
                .map((id, _) => FloorLayout.Stop.Station(id))
            }
          def animate(): Unit =
            def frame(time: Double): Unit =
              if phase.now().isDefined && canvas.ref.isConnected then
                phase.set(Some((time % FloorPanel.cycle) / FloorPanel.cycle))
                val _ = window.requestAnimationFrame(next => frame(next))
            phase.set(Some(0.0))
            val _ = window.requestAnimationFrame(next => frame(next))
          Seq(
            layout.changes --> (_.foreach(fitted)),
            size.signal.changes --> (_ => camera.set(None)),
            camera.signal.combineWith(layout).changes --> {
              case (None, Some(found))              => fitted(found)
              case (Some(_) | None, Some(_) | None) => ()
            },
            floor
              .combineWith(layout, camera.signal, current.signal, phase.signal, size.signal)
              .changes --> { (view, found, seen, focus, moving, area) =>
              for
                shown <- view
                arranged <- found
                placed <- seen
              do FloorPanel.paint(canvas.ref, FloorPanel.Frame(shown, arranged, placed, iso, focus, moving), area)
            },
            floor.combineWith(layout, SystemMotion.watched).changes --> { (view, found, system) =>
              val wanted = system == SystemMotion.Full &&
                view.zip(found).exists((shown, arranged) => FloorScene.of(shown, arranged, None, 0, None).moving)
              if wanted && phase.now().isEmpty then animate()
              else if !wanted then phase.set(None)
            },
            onPointerDown --> { event =>
              dragging.set(Some(local(event)))
              canvas.ref.setPointerCapture(event.pointerId)
            },
            onPointerUp --> (_ => dragging.set(None)),
            onPointerCancel --> (_ => dragging.set(None)),
            onPointerMove.compose(_.withCurrentValueOf(floor, layout)) --> { (event, view, found) =>
              dragging.now() match
                case Some((x0, y0)) =>
                  val (x, y) = local(event)
                  camera.update(
                    _.map(seen => FloorPainter.Camera(zoom = seen.zoom, x = seen.x + x - x0, y = seen.y + y - y0))
                  )
                  dragging.set(Some((x, y)))
                case None =>
                  for
                    shown <- view
                    arranged <- found
                    stop <- hit(shown, arranged, local(event))
                  do current.set(Some(stop))
            },
            onDblClick.compose(_.withCurrentValueOf(floor, layout)) --> { (event, view, found) =>
              for
                shown <- view
                arranged <- found
                stop <- hit(shown, arranged, local(event))
                opens <- FloorPanel.opened(shown, stop)
              do open(opens)
            },
            onWheel.preventDefault --> { event =>
              val (x, y) = local(event)
              val least = FloorPanel.setting(canvas.ref, Token.FloorZoomMin).getOrElse(0.2)
              camera.update(_.map { seen =>
                val zoom = (seen.zoom * exp(-event.deltaY / 500)).max(least).min(most)
                val ratio = zoom / seen.zoom
                FloorPainter.Camera(zoom = zoom, x = x - (x - seen.x) * ratio, y = y - (y - seen.y) * ratio)
              })
            },
            onMountUnmountCallbackWithState(
              mount = _ =>
                val observer = ResizeObserver((_, _) =>
                  size.set((canvas.ref.clientWidth.toDouble, canvas.ref.clientHeight.toDouble))
                )
                observer.observe(canvas.ref)
                observer
              ,
              unmount = (_, observer) =>
                observer.foreach(_.disconnect())
                phase.set(None)
            )
          )
        }
      ),
      ul(
        Classes.of(Class.FloorProxies),
        aria.label := "Workflow floor. Tab to a building or a pipe; the arrow keys follow the pipes.",
        children <-- floor
          .combineWith(layout)
          .map((view, found) => view.zip(found).fold(Vector.empty)(FloorPanel.proxies))
          .split(_.stop)((stop, _, proxy) =>
            li(
              button(
                Classes.of(Class.FloorProxy),
                typ := "button",
                dataAttr("stop") := FloorPanel.stopKey(stop),
                aria.label <-- proxy.map(_.label),
                Classes.when(current.signal.map(_.contains(stop)), Class.IsCurrent),
                inContext(self =>
                  proxy.combineWith(camera.signal) --> { (shown, seen) =>
                    seen.foreach(placed => FloorPanel.place(self.ref, shown.at, placed, (Token.FloorX, Token.FloorY)))
                  }
                ),
                onFocus --> (_ => current.set(Some(stop))),
                onMouseEnter --> (_ => current.set(Some(stop))),
                onClick.compose(_.withCurrentValueOf(floor)) --> { (_, view) =>
                  view.flatMap(FloorPanel.opened(_, stop)).foreach(open)
                },
                onKeyDown.compose(_.withCurrentValueOf(floor, layout)) --> { (event, view, found) =>
                  view
                    .zip(found)
                    .foreach((shown, arranged) => FloorPanel.keyed(event, stop, (shown, arranged), current))
                }
              )
            )
          )
      ),
      div(
        Classes.of(Class.FloorTip),
        role := "tooltip",
        Classes.when(current.signal.map(_.isEmpty), Class.IsHidden),
        inContext(tip =>
          current.signal.combineWith(floor, layout, camera.signal) --> { (focus, view, found, seen) =>
            for
              stop <- focus
              (shown, arranged) <- view.zip(found)
              placed <- seen
              proxy <- FloorPanel.proxies((shown, arranged)).find(_.stop == stop)
            do FloorPanel.place(tip.ref, proxy.at, placed, (Token.FloorTipX, Token.FloorTipY))
          }
        ),
        child <-- current.signal
          .combineWith(floor)
          .map((focus, view) => focus.zip(view).fold(emptyNode)((stop, shown) => FloorPanel.card(shown, stop, open))),
        onMouseLeave --> (_ => current.set(None))
      )
    )

object FloorPanel:
  val cycle: Double = 1700

  final case class Proxy(stop: FloorLayout.Stop, label: String, at: (Double, Double)) derives CanEqual

  final case class Frame(
      view: FloorView,
      layout: FloorLayout,
      camera: FloorPainter.Camera,
      iso: FloorLayout.Iso,
      focus: Option[FloorLayout.Stop],
      phase: Option[Double]
  )

  type Pixels = Pixels.T
  object Pixels extends Newtype[Double, Pure]:
    def of(value: Double): Pixels = carry(value)

  private object Words extends Newtype[String, Pure]:
    def of(text: FloorView.Text): String = unwrap(lift.carried(text))

  private object Numbers extends Newtype[Int, Pure]:
    def of(count: FloorView.Count): Int = unwrap(lift.carried(count))

  private object Minutes extends Newtype[Long, Pure]:
    def of(minutes: FloorView.Minutes): Long = unwrap(lift.carried(minutes))

  private def written(id: FloorView.Id): String = summon[DomValue[FloorView.Id]].write(id)

  def setting(at: Element, token: Token): Option[Double] =
    window.getComputedStyle(at).getPropertyValue(s"--${token.name}").trim.toDoubleOption.filter(_.isFinite)

  def place(element: HTMLElement, at: (Double, Double), camera: FloorPainter.Camera, properties: (Token, Token)): Unit =
    val (x, y) = at
    val (across, down) = properties
    element.writeProperty(s"--${across.name}", Pixels.of(camera.x + camera.zoom * x))
    element.writeProperty(s"--${down.name}", Pixels.of(camera.y + camera.zoom * y))

  def legend: HtmlElement =
    detailsTag(
      Classes.of(Class.FloorLegend),
      summaryTag(Classes.of(Class.Btn, Class.BtnSm, Class.BtnGhost), "Legend"),
      ul(FloorView.Building.values.toVector.map(building => li(does(building)))),
      ul(
        li("Green and black arrow tape, moving: work flows along the pipe."),
        li("Amber and black, still, with a clock tag: it waits by design (a free place, a retry, the autopilot)."),
        li("Red and black, still, a white stop bar and a ! tag: it is stuck and the tag says why."),
        li("Grey, no arrows: nothing comes down the pipe."),
        li("A spark on a mast: the station uses a model. Lit windows and a moving part: it works now."),
        li("Cards over a building: its queue, the next item lowest, fading upward, +N when more wait.")
      )
    )

  def statusLine(state: Loaded[FloorView]): String = state match
    case Loaded.Ready(view)                 => summary(view)
    case Loaded.Loading(Some(view))         => summary(view)
    case Loaded.Loading(None) | Loaded.Idle => "Reading the floor…"
    case Loaded.Failed(error)               => summon[DomValue[Problem.Text]].write(error.problems.head.text)
    case Loaded.Unreachable(_)              => "The server does not answer."
    case Loaded.Garbled                     => "The server's answer could not be read."

  def summary(view: FloorView): String =
    val working = view.lines.count(_.status == FloorView.Status.Working)
    val stopped = view.lines.count(_.status == FloorView.Status.Issue)
    val scheduled = view.lines.count(_.status == FloorView.Status.Scheduled)
    s"$working working · $stopped stopped · $scheduled scheduled · ${Words.of(view.mode)} pass" +
      (if view.draining == FloorView.Flag(literal = true) then " · draining" else "")

  def does(building: FloorView.Building): String = building match
    case FloorView.Building.Radar => "Radar station: looks for legal copies of a goal's papers"
    case FloorView.Building.Shed  =>
      "Open shed: fetched copies stacked until the ingest lets them in (a buffer by design)"
    case FloorView.Building.Library   => "Library: enriches a new source with its dates, places and findings"
    case FloorView.Building.Drafting  => "Drafting table: draws up a goal's plan"
    case FloorView.Building.Board     => "Notice board: proposes articles as pinned cards"
    case FloorView.Building.Writer    => "Writing desk: compiles an article page by page"
    case FloorView.Building.Magnifier => "Review desk: a panel checks an article under the glass"
    case FloorView.Building.Booth     =>
      "Booth: a decision; a person when it waits for you, a robot when the autopilot decides"
    case FloorView.Building.Tray     => "In-tray: a list that waits for you"
    case FloorView.Building.Tower    => "Clock tower: the scheduler's passes"
    case FloorView.Building.Workshop => "Workshop: other work the agents or the server do"

  def stopKey(stop: FloorLayout.Stop): String = stop match
    case FloorLayout.Stop.Station(id)    => written(id)
    case FloorLayout.Stop.Pipe(from, to) => s"${written(from)}>${written(to)}"

  def proxies(floor: (FloorView, FloorLayout)): Vector[Proxy] =
    val (view, layout) = floor
    val iso = FloorLayout.Iso(cell = FloorArt.baseCell, height = FloorArt.baseCell / 2)
    val labels = view.nodes.map(node => node.id -> Words.of(node.label)).toMap
    layout.order.flatMap {
      case stop @ FloorLayout.Stop.Station(id) =>
        for
          node <- view.nodes.find(_.id == id)
          cell <- layout.cell(id)
        yield Proxy(
          stop,
          s"${Words.of(node.label)}. ${does(node.building)}. ${Numbers.of(node.queued)} waiting. ${Words.of(node.sign)}.",
          iso.screen((cell.i, cell.j, 0))
        )
      case stop @ FloorLayout.Stop.Pipe(from, to) =>
        for
          line <- view.lines.find(found => found.from == from && found.to == to)
          if line.status != FloorView.Status.Idle
          route <- layout.routes.find(found => found.from == from && found.to == to)
        yield
          val tape = FloorArt.tape(route.points, line.status, FloorArt.halfWidth(0), None)
          Proxy(
            stop,
            s"${labels.getOrElse(from, written(from))} to ${labels.getOrElse(to, written(to))}: " +
              s"${Words.of(line.status.word)}${line.reason.fold("")(reason => s", ${Words.of(reason)}")}",
            iso.screen((tape.tag.i, tape.tag.j, 0))
          )
    }

  def paint(canvas: HTMLCanvasElement, frame: Frame, area: (Double, Double)): Unit =
    val raw: Any = canvas.getContext("2d")
    raw.asMatchable match
      case context: CanvasRenderingContext2D =>
        val (width, height) = area
        val ratio = window.devicePixelRatio.max(1)
        canvas.width = (width * ratio).toInt.max(1)
        canvas.height = (height * ratio).toInt.max(1)
        val shown = setting(canvas, Token.FloorQueueShown).fold(3)(_.toInt)
        val scaled = FloorPainter.Camera(
          zoom = frame.camera.zoom * ratio,
          x = frame.camera.x * ratio,
          y = frame.camera.y * ratio
        )
        FloorPainter(FloorPainter.read(canvas), frame.iso, scaled).draw(
          context,
          FloorScene.of(frame.view, frame.layout, frame.phase, shown, frame.focus),
          (width * ratio, height * ratio)
        )
      case _ => ()

  def opened(view: FloorView, stop: FloorLayout.Stop): Option[FloorView.Opens] = stop match
    case FloorLayout.Stop.Station(id) => view.nodes.find(_.id == id).map(_.opens)
    case FloorLayout.Stop.Pipe(_, to) => view.nodes.find(_.id == to).map(_.opens)

  def focusable(list: Element, stop: FloorLayout.Stop): Option[HTMLElement] =
    val found = list.querySelectorAll(s"[data-stop=\"${stopKey(stop).replace("\"", "")}\"]")
    (0 until found.length)
      .flatMap(index =>
        found(index).asMatchable match
          case element: HTMLElement => Some(element)
          case _                    => None
      )
      .headOption

  def step(stop: FloorLayout.Stop, key: String, floor: (FloorView, FloorLayout)): Option[FloorLayout.Stop] =
    val (view, layout) = floor
    val stations = layout.cells.filter(placed => view.nodes.exists(_.id == placed.id))
    stop match
      case FloorLayout.Stop.Station(id) =>
        key match
          case "ArrowRight" => layout.routes.find(_.from == id).map(route => FloorLayout.Stop.Station(route.to))
          case "ArrowLeft"  => layout.routes.find(_.to == id).map(route => FloorLayout.Stop.Station(route.from))
          case "ArrowDown" | "ArrowUp" =>
            stations.find(_.id == id).flatMap { here =>
              val column = stations
                .filter(placed => placed.layer == here.layer && (placed.row < 0) == (here.row < 0))
                .sortBy(_.row)
              val index = column.indexWhere(_.id == id)
              column
                .lift(if key == "ArrowDown" then index + 1 else index - 1)
                .map(found => FloorLayout.Stop.Station(found.id))
            }
          case _ => None
      case FloorLayout.Stop.Pipe(from, to) =>
        key match
          case "ArrowRight" => Some(FloorLayout.Stop.Station(to))
          case "ArrowLeft"  => Some(FloorLayout.Stop.Station(from))
          case _            => None

  def keyed(
      event: KeyboardEvent,
      stop: FloorLayout.Stop,
      floor: (FloorView, FloorLayout),
      current: Var[Option[FloorLayout.Stop]]
  ): Unit =
    event.key match
      case "Escape" =>
        event.preventDefault()
        event.stopPropagation()
        current.set(None)
        event.target.asMatchable match
          case element: HTMLElement => element.blur()
          case _                    => ()
      case key =>
        step(stop, key, floor).foreach { next =>
          event.preventDefault()
          current.set(Some(next))
          event.target.asMatchable match
            case element: HTMLElement =>
              Option(element.closest("ul")).foreach(list => focusable(list, next).foreach(_.focus()))
            case _ => ()
        }

  def card(view: FloorView, stop: FloorLayout.Stop, open: FloorView.Opens => Unit): HtmlElement =
    val labels = view.nodes.map(node => node.id -> Words.of(node.label)).toMap
    stop match
      case FloorLayout.Stop.Station(id) =>
        view.nodes.find(_.id == id).fold(div()) { node =>
          val queued = Numbers.of(node.queued)
          val incoming = view.lines.filter(line =>
            line.to == id && line.status != FloorView.Status.Working && line.status != FloorView.Status.Idle
          )
          div(
            h3(Words.of(node.label)),
            p(Classes.of(Class.Muted), does(node.building)),
            p(s"$queued waiting · ${Words.of(node.sign)}"),
            node.decider.map(decider => p(s"Decided by: ${deciderWord(decider)}")),
            incoming.map(line =>
              p(
                Classes.of(statusClass(line.status)),
                s"${Words.of(line.status.word)}: ${line.reason.fold("")(Words.of)} (${Words.of(line.handler)})"
              )
            ),
            Option.when(node.cards.nonEmpty)(
              ol(
                node.cards.map(entry =>
                  li(
                    s"${Words.of(entry.label)} · ${entry.waitedMinutes.fold("")(age)} · ",
                    strong(Words.of(entry.reason))
                  )
                )
              )
            ),
            Option.when(queued > node.cards.size)(p(s"and ${queued - node.cards.size} more")),
            button(
              Classes.of(Class.Btn, Class.BtnSm),
              typ := "button",
              opensLabel(node.opens),
              onClick --> (_ => open(node.opens))
            )
          )
        }
      case FloorLayout.Stop.Pipe(from, to) =>
        view.lines.find(line => line.from == from && line.to == to).fold(div()) { line =>
          div(
            h3(s"${labels.getOrElse(from, written(from))} → ${labels.getOrElse(to, written(to))}"),
            p(
              Classes.of(statusClass(line.status)),
              strong(Words.of(line.status.word)),
              line.reason.fold("")(reason => s": ${Words.of(reason)}")
            ),
            p(s"Who handles it: ${Words.of(line.handler)}"),
            p(s"${Numbers.of(line.count)} waiting at ${labels.getOrElse(to, written(to))}")
          )
        }

  private def deciderWord(decider: FloorView.Decider): String = decider match
    case FloorView.Decider.You       => "you"
    case FloorView.Decider.Autopilot => "the autopilot"

  def age(minutes: FloorView.Minutes): String =
    val total = Minutes.of(minutes)
    if total < 60 then s"$total min" else if total < 60 * 48 then s"${total / 60} h" else s"${total / (60 * 24)} d"

  private def opensLabel(opens: FloorView.Opens): String = opens match
    case FloorView.Opens.Runs      => "Open the runs"
    case FloorView.Opens.Managers  => "Open the managers"
    case FloorView.Opens.Approvals => "Open the approvals"
    case FloorView.Opens.Acquire   => "Open the list to acquire"
    case FloorView.Opens.Tasks     => "Open the backlog"
    case FloorView.Opens.Scheduler => "Open the research overview"

  private def statusClass(status: FloorView.Status): Class = status match
    case FloorView.Status.Working   => Class.FloorWorking
    case FloorView.Status.Scheduled => Class.FloorScheduled
    case FloorView.Status.Issue     => Class.FloorIssue
    case FloorView.Status.Idle      => Class.FloorIdle

  def tabulated(view: FloorView): HtmlElement =
    val labels = view.nodes.map(node => node.id -> Words.of(node.label)).toMap
    def named(id: FloorView.Id): String = labels.getOrElse(id, written(id))
    div(
      h2("Pipes"),
      table(
        thead(tr(th("From"), th("To"), th("Status"), th("Reason"), th("Who handles it"), th("Waiting"))),
        tbody(
          view.lines.map(line =>
            tr(
              td(named(line.from)),
              td(named(line.to)),
              td(Words.of(line.status.word)),
              td(line.reason.fold("")(Words.of)),
              td(Words.of(line.handler)),
              td(Numbers.of(line.count).toString)
            )
          )
        )
      ),
      h2("Buildings"),
      table(
        thead(tr(th("Building"), th("Does"), th("Queue (next first)"), th("In progress"))),
        tbody(
          view.nodes.map { node =>
            val listed = node.cards.map(entry => Words.of(entry.label))
            val more = Numbers.of(node.queued) - listed.size
            tr(
              td(Words.of(node.label)),
              td(does(node.building)),
              td((if listed.isEmpty then "—" else listed.mkString(", ")) + (if more > 0 then s" (+$more)" else "")),
              td(Words.of(node.sign))
            )
          }
        )
      )
    )
