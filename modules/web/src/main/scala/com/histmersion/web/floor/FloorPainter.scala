package com.histmersion
package web.floor

import api.automation.floor.FloorView
import api.kernel.style.Token
import web.floor.FloorArt.{p, Dash, Figure, Ink, Mark, Material, P3}
import web.kernel.map.MapColour

import org.scalajs.dom.{window, CanvasRenderingContext2D, Element}

import scala.math.Pi
import scala.scalajs.js.Array as Dashes

final case class FloorPainter(palette: FloorPainter.Palette, iso: FloorLayout.Iso, camera: FloorPainter.Camera):
  private def scale: Double = iso.cell / FloorArt.baseCell

  def world(at: P3): (Double, Double) =
    val (x, y) = iso.screen((at.i, at.j, at.z))
    (camera.x + camera.zoom * x, camera.y + camera.zoom * y)

  def draw(context: CanvasRenderingContext2D, scene: FloorScene, area: (Double, Double)): Unit =
    val (width, height) = area
    context.setTransform(1, 0, 0, 1, 0, 0)
    context.globalAlpha = 1
    context.fillStyle = palette.colour(Token.FloorGround)
    context.fillRect(0, 0, width, height)
    grid(context, scene.layout.bounds)
    scene.tapes.foreach(tape => tape.figures.foreach(figure(context, _, FloorView.Family.Machine)))
    scene.stations.sortBy(station => (station.cell.i + station.cell.j, station.cell.i)).foreach(station(context, _))
    scene.tapes.foreach(tag(context, _))

  private def grid(context: CanvasRenderingContext2D, bounds: FloorLayout.Bounds): Unit =
    val lowI = (bounds.low.i - 2).floor.toInt
    val highI = (bounds.high.i + 2).ceil.toInt
    val lowJ = (bounds.low.j - 2).floor.toInt
    val highJ = (bounds.high.j + 2).ceil.toInt
    context.strokeStyle = palette.colour(Token.FloorGrid)
    context.lineWidth = 1
    context.beginPath()
    def line(span: (P3, P3)): Unit =
      val (x1, y1) = world(span._1)
      val (x2, y2) = world(span._2)
      context.moveTo(x1, y1)
      context.lineTo(x2, y2)
    (lowI to highI + 1).foreach(i => line((p((i - 0.5, lowJ - 0.5, 0)), p((i - 0.5, highJ + 0.5, 0)))))
    (lowJ to highJ + 1).foreach(j => line((p((lowI - 0.5, j - 0.5, 0)), p((highI + 0.5, j - 0.5, 0)))))
    context.stroke()

  private def shifted(at: P3, cell: FloorLayout.Cell): P3 = p((at.i + cell.i, at.j + cell.j, at.z))

  private def station(context: CanvasRenderingContext2D, drawn: FloorScene.Station): Unit =
    val family = drawn.family
    (FloorArt.plot ++ drawn.drawing.figures ++ drawn.flag).foreach {
      case Figure.Face(points, ink) => figure(context, Figure.Face(points.map(shifted(_, drawn.cell)), ink), family)
      case Figure.Rod((from, to), width, ink, dash) =>
        figure(context, Figure.Rod((shifted(from, drawn.cell), shifted(to, drawn.cell)), width, ink, dash), family)
      case Figure.Sprite(anchor, marks) => figure(context, Figure.Sprite(shifted(anchor, drawn.cell), marks), family)
    }
    val (x, y) = world(p((drawn.cell.i, drawn.cell.j, 0)))
    val unit = scale * camera.zoom
    if drawn.focused then
      context.strokeStyle = palette.colour(Token.FloorAgent)
      context.lineWidth = 2.5
      context.beginPath()
      Vector(p((-0.5, -0.5, 0)), p((0.5, -0.5, 0)), p((0.5, 0.5, 0)), p((-0.5, 0.5, 0)))
        .map(corner => world(shifted(corner, drawn.cell)))
        .zipWithIndex
        .foreach { case ((px, py), index) => if index == 0 then context.moveTo(px, py) else context.lineTo(px, py) }
      context.closePath()
      context.stroke()
    drawn.cards.zipWithIndex.foreach { (card, rank) =>
      val top = y + (drawn.drawing.roof - rank * 17) * unit
      context.globalAlpha = (1 - rank * palette.fade).max(0.2)
      roundRect(context, (x - 52 * unit, top - 7 * unit, 104 * unit, 14 * unit), 4 * unit)
      context.fillStyle = palette.colour(Token.FloorCard)
      context.fill()
      context.strokeStyle = palette.colour(Token.FloorCardEdge)
      context.lineWidth = 1
      context.stroke()
      text(context, card, (x, top + 3.5 * unit), 9.5 * unit, Token.FloorInk, FloorPainter.Weight.Regular)
      context.globalAlpha = 1
    }
    drawn.more.foreach(more =>
      text(
        context,
        more,
        (x, y + (drawn.drawing.roof - drawn.cards.size * 17 + 3) * unit),
        10 * unit,
        Token.FloorInkSoft,
        FloorPainter.Weight.Bold
      )
    )
    text(context, drawn.label, (x, y + 40 * unit), 11 * unit, Token.FloorInk, FloorPainter.Weight.Bold)
    text(context, drawn.sign, (x, y + 52 * unit), 9.5 * unit, Token.FloorInkSoft, FloorPainter.Weight.Regular)

  private def tag(context: CanvasRenderingContext2D, drawn: FloorScene.Tape): Unit =
    drawn.tag.foreach { words =>
      val (x, y) = world(p((drawn.anchor.i, drawn.anchor.j, 0)))
      val unit = scale * camera.zoom
      context.font = s"600 ${10 * unit}px ${palette.font}"
      val width = context.measureText(words).width + 26 * unit
      roundRect(context, (x - width / 2, y, width, 17 * unit), 8 * unit)
      context.fillStyle = palette.colour(Token.FloorCard)
      context.fill()
      context.strokeStyle = palette.status(drawn.status)
      context.lineWidth = 1.6
      context.stroke()
      context.textAlign = "left"
      context.fillStyle = palette.status(drawn.status)
      context.fillText(drawn.mark, x - width / 2 + 8 * unit, y + 12.5 * unit)
      context.fillStyle = palette.colour(Token.FloorInk)
      context.fillText(words, x - width / 2 + 19 * unit, y + 12.5 * unit)
    }

  private def text(
      context: CanvasRenderingContext2D,
      words: String,
      at: (Double, Double),
      size: Double,
      ink: Token,
      weight: FloorPainter.Weight
  ): Unit =
    val (x, y) = at
    context.font = s"${weight.css} ${size}px ${palette.font}"
    context.textAlign = "center"
    context.lineJoin = "round"
    context.lineWidth = 3
    context.strokeStyle = palette.colour(Token.FloorGround)
    context.strokeText(words, x, y)
    context.fillStyle = palette.colour(ink)
    context.fillText(words, x, y)

  private def roundRect(context: CanvasRenderingContext2D, frame: FloorArt.Rect, round: Double): Unit =
    val (x, y, w, h) = frame
    val radius = round.min(w / 2).min(h / 2).max(0)
    context.beginPath()
    context.moveTo(x + radius, y)
    context.lineTo(x + w - radius, y)
    context.arc(x + w - radius, y + radius, radius, -Pi / 2, 0)
    context.lineTo(x + w, y + h - radius)
    context.arc(x + w - radius, y + h - radius, radius, 0, Pi / 2)
    context.lineTo(x + radius, y + h)
    context.arc(x + radius, y + h - radius, radius, Pi / 2, Pi)
    context.lineTo(x, y + radius)
    context.arc(x + radius, y + radius, radius, Pi, 3 * Pi / 2)
    context.closePath()

  private def figure(context: CanvasRenderingContext2D, drawn: Figure, family: FloorView.Family): Unit = drawn match
    case Figure.Face(points, ink) =>
      context.globalAlpha = palette.alpha(ink)
      context.beginPath()
      points.map(world).zipWithIndex.foreach { case ((x, y), index) =>
        if index == 0 then context.moveTo(x, y) else context.lineTo(x, y)
      }
      context.closePath()
      context.fillStyle = palette.ink(ink, family)
      context.fill()
      context.globalAlpha = 1
    case Figure.Rod((from, to), width, ink, dash) =>
      val (x1, y1) = world(from)
      val (x2, y2) = world(to)
      val unit = scale * camera.zoom
      context.globalAlpha = palette.alpha(ink)
      context.strokeStyle = palette.ink(ink, family)
      context.lineWidth = (width * unit).max(0.6)
      context.lineCap = "round"
      context.setLineDash(dash match
        case Dash.Dashed => Dashes(4 * unit, 4 * unit)
        case Dash.Solid  => Dashes())
      context.beginPath()
      context.moveTo(x1, y1)
      context.lineTo(x2, y2)
      context.stroke()
      context.setLineDash(Dashes())
      context.globalAlpha = 1
    case Figure.Sprite(anchor, marks) =>
      val (x, y) = world(anchor)
      val unit = scale * camera.zoom
      context.save()
      context.translate(x, y)
      context.scale(unit, unit)
      marks.foreach(mark(context, _, family))
      context.restore()

  private def mark(context: CanvasRenderingContext2D, drawn: Mark, family: FloorView.Family): Unit = drawn match
    case Mark.Box(frame, round, ink, edge) =>
      roundRect(context, frame, round)
      context.fillStyle = palette.ink(ink, family)
      context.fill()
      edge.foreach { line =>
        context.strokeStyle = palette.ink(line, family)
        context.lineWidth = 1
        context.stroke()
      }
    case Mark.Dot((x, y), radius, ink) =>
      context.globalAlpha = palette.alpha(ink)
      context.beginPath()
      context.arc(x, y, radius, 0, 2 * Pi)
      context.fillStyle = palette.ink(ink, family)
      context.fill()
      context.globalAlpha = 1
    case Mark.Oval((x, y), (rx, ry), turn, ink, edge, thickness) =>
      context.beginPath()
      context.ellipse(x, y, rx, ry, turn * Pi / 180, 0, 2 * Pi)
      context.globalAlpha = palette.alpha(ink)
      context.fillStyle = palette.ink(ink, family)
      context.fill()
      context.globalAlpha = 1
      context.strokeStyle = palette.ink(edge, family)
      context.lineWidth = thickness
      context.stroke()
    case Mark.Stroke(((x1, y1), (x2, y2)), width, ink) =>
      context.strokeStyle = palette.ink(ink, family)
      context.lineWidth = width
      context.lineCap = "round"
      context.beginPath()
      context.moveTo(x1, y1)
      context.lineTo(x2, y2)
      context.stroke()
    case Mark.Poly(points, ink, edge) =>
      context.beginPath()
      points.zipWithIndex.foreach { case ((x, y), index) =>
        if index == 0 then context.moveTo(x, y) else context.lineTo(x, y)
      }
      context.closePath()
      context.fillStyle = palette.ink(ink, family)
      context.fill()
      edge.foreach { line =>
        context.strokeStyle = palette.ink(line, family)
        context.lineWidth = 0.8
        context.stroke()
      }

object FloorPainter:
  enum Weight(val css: String) derives CanEqual:
    case Regular extends Weight("400")
    case Bold extends Weight("600")

  final case class Camera(zoom: Double, x: Double, y: Double) derives CanEqual

  object Camera:
    def fitted(bounds: FloorLayout.Bounds, iso: FloorLayout.Iso, area: (Double, Double), most: Double): Camera =
      val (width, height) = area
      val corners = for
        i <- Vector(bounds.low.i - 1, bounds.high.i + 1)
        j <- Vector(bounds.low.j - 1, bounds.high.j + 1)
      yield iso.screen((i, j, 0))
      val left = corners.map(_._1).minOption.getOrElse(0.0)
      val right = corners.map(_._1).maxOption.getOrElse(0.0)
      val top = corners.map(_._2).minOption.getOrElse(0.0) - iso.cell
      val bottom = corners.map(_._2).maxOption.getOrElse(0.0) + iso.cell / 2
      val zoom = (width / (right - left).max(1)).min(height / (bottom - top).max(1)).min(most).max(0.05)
      Camera(zoom = zoom, x = width / 2 - zoom * (left + right) / 2, y = height / 2 - zoom * (top + bottom) / 2)

  final case class Palette(
      colours: Map[Token, FloorTint],
      raw: Map[Token, String],
      light: FloorTint,
      shade: FloorTint,
      fade: Double,
      font: String
  ):
    def colour(token: Token): String = colours.get(token).fold(raw.getOrElse(token, shade.css))(_.css)

    private def tint(token: Token): FloorTint = colours.getOrElse(token, shade)

    private def family(of: FloorView.Family): Token = of match
      case FloorView.Family.Agent   => Token.FloorAgent
      case FloorView.Family.Machine => Token.FloorMachine
      case FloorView.Family.Buffer  => Token.FloorBuffer
      case FloorView.Family.Person  => Token.FloorPerson
      case FloorView.Family.Control => Token.FloorControl

    private def material(of: Material, owner: FloorView.Family): FloorTint = of match
      case Material.Body  => tint(family(owner))
      case Material.Steel => tint(Token.FloorSteel)
      case Material.Wood  => tint(Token.FloorWood)
      case Material.Paper => tint(Token.FloorPaper)
      case Material.Dark  => tint(Token.FloorFigure)

    def status(of: FloorView.Status): String = colour(FloorPainter.statusToken(of))

    def alpha(ink: Ink): Double = ink match
      case Ink.SparkGlow => 0.2
      case Ink.LensGlass => 0.35
      case Ink.TapeEdge  => 0.35
      case Ink.Top(_) | Ink.Left(_) | Ink.Right(_) | Ink.Hole(_) | Ink.Lit | Ink.Unlit | Ink.Paper | Ink.TextLine |
          Ink.Blueprint | Ink.BlueprintLine | Ink.Pin | Ink.Figure | Ink.RobotBody | Ink.RobotEdge | Ink.Spine(_) |
          Ink.Mast | Ink.Spark | Ink.SparkEdge | Ink.DishFill | Ink.DishEdge | Ink.LensRim | Ink.LensHandle |
          Ink.ClockFace | Ink.Hand | Ink.GateUnder | Ink.GateArm | Ink.StampHandle | Ink.StampFoot | Ink.Plot |
          Ink.Tape(_) | Ink.TapeDark(_) | Ink.StopBar | Ink.StopEdge =>
        1

    def ink(ink: Ink, owner: FloorView.Family): String = ink match
      case Ink.Top(of)       => material(of, owner).toward(light, 0.4).css
      case Ink.Left(of)      => material(of, owner).toward(light, 0.12).css
      case Ink.Right(of)     => material(of, owner).toward(shade, 0.28).css
      case Ink.Hole(of)      => material(of, owner).toward(shade, 0.65).css
      case Ink.Lit           => colour(Token.FloorLit)
      case Ink.Unlit         => colour(Token.FloorUnlit)
      case Ink.Paper         => colour(Token.FloorPaper)
      case Ink.TextLine      => colour(Token.FloorInkSoft)
      case Ink.Blueprint     => colour(Token.FloorBlueprint)
      case Ink.BlueprintLine => tint(Token.FloorBlueprint).toward(light, 0.65).css
      case Ink.Pin           => colour(Token.FloorIssue)
      case Ink.Figure        => colour(Token.FloorFigure)
      case Ink.RobotBody     => colour(Token.FloorSteel)
      case Ink.RobotEdge     => colour(Token.FloorFigure)
      case Ink.Spine(kind)   =>
        val base = kind match
          case 0 => tint(Token.FloorIssue)
          case 1 => tint(Token.FloorBlueprint)
          case 2 => tint(Token.FloorScheduled)
          case _ => tint(Token.FloorWorking)
        base.toward(shade, 0.25).css
      case Ink.Mast                            => colour(Token.FloorInkSoft)
      case Ink.Spark                           => colour(Token.FloorAgent)
      case Ink.SparkEdge                       => light.css
      case Ink.SparkGlow                       => colour(Token.FloorAgent)
      case Ink.DishFill                        => colour(Token.FloorPaper)
      case Ink.DishEdge                        => colour(Token.FloorSteel)
      case Ink.LensGlass                       => light.css
      case Ink.LensRim                         => colour(Token.FloorFigure)
      case Ink.LensHandle                      => colour(Token.FloorWood)
      case Ink.ClockFace                       => colour(Token.FloorPaper)
      case Ink.Hand                            => colour(Token.FloorInk)
      case Ink.GateUnder                       => light.css
      case Ink.GateArm                         => colour(Token.FloorIssue)
      case Ink.StampHandle                     => colour(Token.FloorWood)
      case Ink.StampFoot                       => colour(Token.FloorIssue)
      case Ink.Plot                            => colour(Token.FloorPlot)
      case Ink.Tape(of)                        => status(of)
      case Ink.TapeDark(FloorView.Status.Idle) => colour(Token.FloorIdleDark)
      case Ink.TapeDark(FloorView.Status.Working | FloorView.Status.Scheduled | FloorView.Status.Issue) =>
        colour(Token.FloorTapeDark)
      case Ink.TapeEdge => colour(Token.FloorTapeDark)
      case Ink.StopBar  => light.css
      case Ink.StopEdge => colour(Token.FloorIssue)

  def statusToken(of: FloorView.Status): Token = of match
    case FloorView.Status.Working   => Token.FloorWorking
    case FloorView.Status.Scheduled => Token.FloorScheduled
    case FloorView.Status.Issue     => Token.FloorIssue
    case FloorView.Status.Idle      => Token.FloorIdle

  def tokens: Vector[Token] = Vector(
    Token.FloorGround,
    Token.FloorGrid,
    Token.FloorPlot,
    Token.FloorInk,
    Token.FloorInkSoft,
    Token.FloorLit,
    Token.FloorUnlit,
    Token.FloorAgent,
    Token.FloorMachine,
    Token.FloorPerson,
    Token.FloorControl,
    Token.FloorBuffer,
    Token.FloorWorking,
    Token.FloorScheduled,
    Token.FloorIssue,
    Token.FloorIdle,
    Token.FloorIdleDark,
    Token.FloorTapeDark,
    Token.FloorPaper,
    Token.FloorWood,
    Token.FloorSteel,
    Token.FloorBlueprint,
    Token.FloorFigure,
    Token.FloorCard,
    Token.FloorCardEdge,
    Token.FloorShade,
    Token.FloorLight
  )

  def read(at: Element): Palette =
    val raw = tokens.map(token => token -> MapColour.of(token, at).css).toMap
    val colours = raw.flatMap((token, text) => FloorTint.parse(text).map(token -> _))
    val style = window.getComputedStyle(at)
    Palette(
      colours = colours,
      raw = raw,
      light = colours.getOrElse(Token.FloorLight, FloorTint(red = 255, green = 255, blue = 255)),
      shade = colours.getOrElse(Token.FloorShade, FloorTint(red = 0, green = 0, blue = 0)),
      fade = style.getPropertyValue(s"--${Token.FloorQueueFade.name}").trim.toDoubleOption.getOrElse(0.25),
      font = style.fontFamily
    )
