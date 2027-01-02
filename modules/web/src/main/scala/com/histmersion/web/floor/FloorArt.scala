package com.histmersion
package web.floor

import api.automation.floor.FloorView

import scala.math.{abs, cos, log10, min, sin, Pi}

object FloorArt:
  final case class P3(i: Double, j: Double, z: Double) derives CanEqual

  type Span = (Double, Double)
  type Extent = (Span, Span, Span)
  type Rect = (Double, Double, Double, Double)

  enum Material derives CanEqual:
    case Body, Steel, Wood, Paper, Dark

  enum Dash derives CanEqual:
    case Solid, Dashed

  enum Ink derives CanEqual:
    case Top(material: Material)
    case Left(material: Material)
    case Right(material: Material)
    case Hole(material: Material)
    case Lit, Unlit, Paper, TextLine, Blueprint, BlueprintLine, Pin, Figure, RobotBody, RobotEdge
    case Spine(shade: Int)
    case Mast, Spark, SparkEdge, SparkGlow, DishFill, DishEdge, LensGlass, LensRim, LensHandle
    case ClockFace, Hand, GateUnder, GateArm, StampHandle, StampFoot, Plot
    case Tape(status: FloorView.Status)
    case TapeDark(status: FloorView.Status)
    case TapeEdge, StopBar, StopEdge

  enum Mark derives CanEqual:
    case Box(frame: Rect, round: Double, ink: Ink, edge: Option[Ink])
    case Dot(centre: Span, radius: Double, ink: Ink)
    case Oval(centre: Span, radii: Span, turn: Double, ink: Ink, edge: Ink, thickness: Double)
    case Stroke(span: (Span, Span), width: Double, ink: Ink)
    case Poly(points: Vector[Span], ink: Ink, edge: Option[Ink])

  enum Figure derives CanEqual:
    case Face(points: Vector[P3], ink: Ink)
    case Rod(span: (P3, P3), width: Double, ink: Ink, dash: Dash)
    case Sprite(anchor: P3, marks: Vector[Mark])

  final case class Look(
      building: FloorView.Building,
      models: Boolean,
      active: Boolean,
      waiting: Boolean,
      autopilot: Boolean,
      count: Int,
      phase: Option[Double]
  ) derives CanEqual

  final case class Drawing(figures: Vector[Figure], roof: Double) derives CanEqual

  final case class Tape(figures: Vector[Figure], tag: FloorLayout.Point) derives CanEqual

  val baseCell: Double = 112
  private def half: Double = baseCell / 2
  private def quarter: Double = baseCell / 4
  private val stripe: Double = 0.2
  private val arrows: Double = 1.2

  def p(at: (Double, Double, Double)): P3 =
    val (i, j, z) = at
    P3(i = i, j = j, z = z)

  def screenY(at: P3): Double = (at.i + at.j) * quarter - at.z * half

  def box(material: Material, extent: Extent): Vector[Figure] =
    val ((i0, i1), (j0, j1), (z0, z1)) = extent
    Vector(
      Figure.Face(Vector(p((i0, j1, z0)), p((i1, j1, z0)), p((i1, j1, z1)), p((i0, j1, z1))), Ink.Left(material)),
      Figure.Face(Vector(p((i1, j0, z0)), p((i1, j1, z0)), p((i1, j1, z1)), p((i1, j0, z1))), Ink.Right(material)),
      Figure.Face(Vector(p((i0, j0, z1)), p((i1, j0, z1)), p((i1, j1, z1)), p((i0, j1, z1))), Ink.Top(material))
    )

  def leftWall(j: Double, rect: Rect, ink: Ink): Figure =
    val (u0, v0, u1, v1) = rect
    Figure.Face(Vector(p((u0, j, v0)), p((u1, j, v0)), p((u1, j, v1)), p((u0, j, v1))), ink)

  def rightWall(i: Double, rect: Rect, ink: Ink): Figure =
    val (u0, v0, u1, v1) = rect
    Figure.Face(Vector(p((i, -u0, v0)), p((i, -u1, v0)), p((i, -u1, v1)), p((i, -u0, v1))), ink)

  def onLevel(plane: Span)(at: Span): P3 =
    val (z, slope) = plane
    val (u, v) = at
    p((u, v, z - slope * u))

  def level(plane: Span, rect: Rect, ink: Ink): Figure =
    val (u0, v0, u1, v1) = rect
    Figure.Face(Vector((u0, v0), (u1, v0), (u1, v1), (u0, v1)).map(onLevel(plane)), ink)

  private def rod(span: (P3, P3), width: Double, ink: Ink): Figure = Figure.Rod(span, width, ink, Dash.Solid)

  private def window(active: Boolean): Ink = if active then Ink.Lit else Ink.Unlit

  def steps(range: (Double, Double, Double)): Vector[Double] =
    val (from, until, step) = range
    Iterator.iterate(from)(_ + step).takeWhile(_ < until - 0.001).toVector

  private def spark(look: Look, at: P3): (Vector[Figure], Double) =
    if !look.models then (Vector.empty, screenY(at))
    else
      val top = P3(i = at.i, j = at.j, z = at.z + 0.34)
      val glow = look.phase.fold(0.0)(phase => 2 + 2 * sin(2 * Pi * phase))
      val star = Vector(
        (0.0, -6.5),
        (1.95, -1.95),
        (6.5, 0.0),
        (1.95, 1.95),
        (0.0, 6.5),
        (-1.95, 1.95),
        (-6.5, 0.0),
        (-1.95, -1.95)
      )
      (
        Vector(
          rod((at, top), 1.4, Ink.Mast),
          Figure.Sprite(
            top,
            Vector(Mark.Dot((0, 0), 9 + glow, Ink.SparkGlow), Mark.Poly(star, Ink.Spark, Some(Ink.SparkEdge)))
          )
        ),
        screenY(top) - 8
      )

  private def person(scale: Double): Vector[Mark] = Vector(
    Mark.Box((-5 * scale, -14 * scale, 10 * scale, 14 * scale), 4.5 * scale, Ink.Figure, None),
    Mark.Dot((0, -18.5 * scale), 4 * scale, Ink.Figure)
  )

  private def robot(scale: Double, lit: Boolean): Vector[Mark] = Vector(
    Mark.Box((-5 * scale, -12 * scale, 10 * scale, 12 * scale), 2 * scale, Ink.RobotBody, Some(Ink.RobotEdge)),
    Mark.Box((-5 * scale, -21 * scale, 10 * scale, 8 * scale), 2 * scale, Ink.RobotBody, Some(Ink.RobotEdge)),
    Mark.Dot((-2 * scale, -17 * scale), 1.4 * scale, window(lit)),
    Mark.Dot((2 * scale, -17 * scale), 1.4 * scale, window(lit))
  )

  private def openStudio(look: Look, height: Double): Vector[Figure] =
    box(Material.Body, ((-0.42, -0.36), (-0.42, 0.4), (0, height))) ++
      box(Material.Body, ((-0.36, 0.4), (-0.42, -0.36), (0, height))) ++
      Vector(
        rightWall(-0.36, (0.08, height * 0.45, 0.3, height * 0.8), window(look.active)),
        leftWall(-0.36, (-0.3, height * 0.45, -0.08, height * 0.8), window(look.active))
      )

  private def textLines(span: Span, rows: (Double, Double, Double))(face: Rect => Figure): Vector[Figure] =
    val (i0, i1) = span
    val (_, _, step) = rows
    steps(rows).map(v => face((i0, v, i1, v + step * 0.45)))

  def building(look: Look): Drawing = look.building match
    case FloorView.Building.Radar     => radar(look)
    case FloorView.Building.Shed      => shed(look)
    case FloorView.Building.Library   => library(look)
    case FloorView.Building.Drafting  => drafting(look)
    case FloorView.Building.Board     => board(look)
    case FloorView.Building.Writer    => writer(look)
    case FloorView.Building.Magnifier => magnifier(look)
    case FloorView.Building.Booth     => booth(look)
    case FloorView.Building.Tray      => tray(look)
    case FloorView.Building.Tower     => tower(look)
    case FloorView.Building.Workshop  => workshop(look)

  private def radar(look: Look): Drawing =
    val walls = box(Material.Body, ((-0.32, 0.32), (-0.32, 0.32), (0, 0.28))) ++
      Vector(-0.24, 0.06).flatMap(u =>
        Vector(
          leftWall(0.32, (u, 0.1, u + 0.18, 0.2), window(look.active)),
          rightWall(0.32, (u, 0.1, u + 0.18, 0.2), window(look.active))
        )
      ) ++ box(Material.Steel, ((-0.05, 0.05), (-0.05, 0.05), (0.28, 0.5)))
    val dishAt = p((0, 0, 0.58))
    val turn = look.phase.fold(1.0)(phase => cos(2 * Pi * phase))
    val dish = Figure.Sprite(
      dishAt,
      Vector(
        Mark.Oval(
          centre = (0, 0),
          radii = (20 * abs(turn).max(0.15), 9),
          turn = -24,
          ink = Ink.DishFill,
          edge = Ink.DishEdge,
          thickness = 1.6
        ),
        Mark.Stroke(((0, 0), (6 * turn, -13)), 1.4, Ink.DishEdge),
        Mark.Dot((6 * turn, -13), 2, window(look.active))
      )
    )
    val (mast, _) = spark(look, p((-0.26, -0.26, 0.28)))
    Drawing(walls ++ Vector(dish) ++ mast, screenY(dishAt) - 18)

  private def shed(look: Look): Drawing =
    val frame = box(Material.Body, ((-0.42, 0.42), (-0.42, 0.42), (0, 0.04))) ++
      box(Material.Body, ((-0.42, -0.36), (-0.36, 0.42), (0.04, 0.44))) ++
      box(Material.Body, ((-0.42, 0.42), (-0.42, -0.36), (0.04, 0.44))) ++
      box(Material.Wood, ((-0.3, -0.04), (-0.3, -0.06), (0.04, 0.26))) ++
      box(Material.Wood, ((0.02, 0.3), (-0.3, -0.06), (0.04, 0.22)))
    val bundles = Vector(
      ((-0.3, -0.04), (0.06, 0.3), 0.04),
      ((0.06, 0.32), (0.06, 0.3), 0.04),
      ((-0.28, -0.06), (0.08, 0.28), 0.13),
      ((0.08, 0.3), (0.08, 0.28), 0.13)
    ).take(min(4, 2 + look.count)).flatMap { (along, across, z) =>
      val middle = (along._1 + along._2) / 2
      box(Material.Paper, (along, across, (z, z + 0.09))) :+
        leftWall(across._2, (middle - 0.015, z, middle + 0.015, z + 0.09), Ink.Pin)
    }
    val roof = box(Material.Body, ((-0.44, 0.44), (-0.44, -0.02), (0.44, 0.49))) ++
      box(Material.Steel, ((0.38, 0.42), (-0.06, -0.02), (0.04, 0.44)))
    Drawing(frame ++ bundles ++ roof, screenY(p((0, 0, 0.49))) - 26)

  private def library(look: Look): Drawing =
    val spines = Vector(0, 1, 2, 3, 1, 0, 3, 2, 0, 1).zipWithIndex.map { (shade, k) =>
      val u = -0.28 + k * 0.057
      leftWall(0.3, (u, 0.06, u + 0.047, 0.21 + ((k * 7) % 5) * 0.02), Ink.Spine(shade))
    }
    val house = box(Material.Body, ((-0.36, 0.36), (-0.3, 0.3), (0, 0.38))) ++ Vector(
      Figure.Face(
        Vector(p((-0.38, -0.34, 0.36)), p((0.38, -0.34, 0.36)), p((0.38, 0, 0.58)), p((-0.38, 0, 0.58))),
        Ink.Right(Material.Body)
      ),
      Figure.Face(
        Vector(p((-0.38, 0.34, 0.36)), p((0.38, 0.34, 0.36)), p((0.38, 0, 0.58)), p((-0.38, 0, 0.58))),
        Ink.Top(Material.Body)
      ),
      Figure.Face(Vector(p((0.36, -0.3, 0.38)), p((0.36, 0.3, 0.38)), p((0.36, 0, 0.56))), Ink.Right(Material.Body)),
      leftWall(0.3, (-0.3, 0.05, 0.3, 0.31), Ink.Hole(Material.Body))
    ) ++ spines ++ Vector(
      rightWall(0.36, (-0.07, 0, 0.07, 0.2), Ink.Hole(Material.Body)),
      rightWall(0.36, (-0.24, 0.14, -0.13, 0.28), window(look.active)),
      rightWall(0.36, (0.13, 0.14, 0.24, 0.28), window(look.active))
    )
    val (mast, top) = spark(look, p((-0.36, 0, 0.58)))
    Drawing(house ++ mast, top.min(screenY(p((0, 0, 0.58)))) - 4)

  private def drafting(look: Look): Drawing =
    val plane = (0.32, 0.24)
    val legs = Vector((-0.18, -0.2), (-0.18, 0.18), (0.22, -0.2), (0.22, 0.18)).flatMap((i, j) =>
      box(Material.Wood, ((i, i + 0.04), (j, j + 0.04), (0.03, 0.26)))
    )
    val sheet = onLevel(plane)
    val grid =
      steps((-0.12, 0.26, 0.08)).map(u => rod((sheet((u, -0.21)), sheet((u, 0.21))), 0.8, Ink.BlueprintLine)) ++ steps(
        (-0.13, 0.21, 0.08)
      ).map(v => rod((sheet((-0.2, v)), sheet((0.26, v))), 0.8, Ink.BlueprintLine))
    val trace = Vector((-0.14, 0.12), (-0.02, -0.06), (0.1, 0.04), (0.2, -0.14))
    val plan =
      trace.zip(trace.drop(1)).map(segment => rod((sheet(segment._1), sheet(segment._2)), 0.8, Ink.BlueprintLine))
    val base = p((-0.3, 0.3, 0.03))
    val bend = p((-0.3, 0.3, 0.62))
    val lampAt = p((0, 0.1, 0.58))
    val lamp = Vector(
      rod((base, bend), 1.4, Ink.Mast),
      rod((bend, lampAt), 1.4, Ink.Mast),
      Figure.Sprite(lampAt, Vector(Mark.Poly(Vector((-7, 5), (7, 5), (3, -2), (-3, -2)), window(look.active), None)))
    )
    val (mast, top) = spark(look, p((-0.34, -0.34, 0.03)))
    Drawing(
      box(Material.Steel, ((-0.4, 0.4), (-0.4, 0.4), (0, 0.03))) ++ legs ++
        Vector(
          level(plane, (-0.24, -0.26, 0.3, 0.26), Ink.Top(Material.Wood)),
          level(plane, (-0.2, -0.21, 0.26, 0.21), Ink.Blueprint)
        ) ++ grid ++ plan ++ lamp ++ mast,
      top.min(screenY(bend)) - 6
    )

  private def board(look: Look): Drawing =
    val cards = Vector(
      (-0.32, 0.38),
      (-0.18, 0.42),
      (-0.03, 0.37),
      (0.12, 0.41),
      (0.26, 0.36),
      (-0.3, 0.22),
      (-0.14, 0.24),
      (0.02, 0.2),
      (0.17, 0.23)
    ).take(look.count.max(0))
      .flatMap((u, z) =>
        Vector(
          rightWall(-0.04, (u, z, u + 0.1, z + 0.11), Ink.Paper),
          rightWall(-0.04, (u + 0.015, z + 0.03, u + 0.085, z + 0.045), Ink.TextLine),
          rightWall(-0.04, (u + 0.015, z + 0.06, u + 0.07, z + 0.075), Ink.TextLine),
          rightWall(-0.04, (u + 0.04, z + 0.09, u + 0.06, z + 0.105), Ink.Pin)
        )
      )
    val stand = box(Material.Wood, ((-0.1, -0.04), (-0.36, -0.32), (0, 0.14))) ++
      box(Material.Wood, ((-0.1, -0.04), (0.32, 0.36), (0, 0.14))) ++
      box(Material.Body, ((-0.1, -0.04), (-0.38, 0.38), (0.14, 0.56))) ++
      Vector(rightWall(-0.04, (-0.35, 0.17, 0.35, 0.53), Ink.Hole(Material.Body)))
    val (mast, top) = spark(look, p((-0.08, -0.4, 0.6)))
    Drawing(
      stand ++ cards ++ box(Material.Body, ((-0.14, 0.02), (-0.42, 0.42), (0.56, 0.6))) ++ mast,
      top.min(screenY(p((0, 0, 0.6)))) - 4
    )

  private def writer(look: Look): Drawing =
    val rise = look.phase.fold(0.0)(phase => -0.08 * (1 - phase))
    val page = Vector(leftWall(-0.075, (-0.17, 0.3 + rise, 0.03, 0.5 + rise), Ink.Paper)) ++
      textLines((-0.15, 0.01), (0.34 + rise, 0.48 + rise, 0.035))(rect => leftWall(-0.075, rect, Ink.TextLine))
    val keys = for
      i <- Vector(-0.16, -0.1, -0.04, 0.02)
      j <- Vector(0.0, 0.06)
    yield level((0.27, 0), (i, j, i + 0.03, j + 0.03), Ink.Hole(Material.Steel))
    val stack = (0 until 5).toVector.flatMap(k =>
      box(Material.Paper, ((0.08, 0.19), (-0.1, 0.03), (0.18 + k * 0.022, 0.198 + k * 0.022)))
    )
    val (mast, _) = spark(look, p((-0.39, -0.39, 0.46)))
    Drawing(
      openStudio(look, 0.46) ++ box(Material.Wood, ((-0.24, 0.22), (-0.14, 0.2), (0, 0.18))) ++
        box(Material.Dark, ((-0.2, 0.06), (-0.1, -0.05), (0.18, 0.34))) ++ page ++
        box(Material.Steel, ((-0.2, 0.06), (-0.07, 0.15), (0.18, 0.27))) ++ keys ++ stack ++ mast,
      screenY(p((-0.39, -0.39, 0.8))) - 10
    )

  private def magnifier(look: Look): Drawing =
    val swing = look.phase.fold(0.0)(phase => sin(2 * Pi * phase))
    val paper = Vector(level((0.18, 0), (-0.14, -0.08, 0.14, 0.14), Ink.Paper)) ++
      textLines((-0.11, 0.11), (-0.05, 0.12, 0.035))(rect => level((0.18, 0), rect, Ink.TextLine))
    val glass = Figure.Sprite(
      p((0, 0.03, 0.34)),
      Vector(
        Mark.Stroke(((9 + 7 * swing, 8 + 3 * swing), (20 + 7 * swing, 18 + 3 * swing)), 4, Ink.LensHandle),
        Mark.Oval(
          centre = (7 * swing, 3 * swing),
          radii = (12, 10),
          turn = 0,
          ink = Ink.LensGlass,
          edge = Ink.LensRim,
          thickness = 3
        )
      )
    )
    val (mast, _) = spark(look, p((-0.39, -0.39, 0.46)))
    Drawing(
      openStudio(look, 0.46) ++ box(Material.Wood, ((-0.24, 0.22), (-0.16, 0.2), (0, 0.18))) ++ paper ++
        Vector(glass) ++ mast,
      screenY(p((-0.39, -0.39, 0.8))) - 10
    )

  private def booth(look: Look): Drawing =
    val lit = look.active || look.waiting
    val front = Vector(
      leftWall(0, (-0.3, 0.22, -0.06, 0.42), Ink.Hole(Material.Body)),
      leftWall(0, (-0.28, 0.36, -0.08, 0.4), window(lit))
    )
    val decider = Figure.Sprite(p((-0.1, 0.2, 0)), if look.autopilot then robot(1.2, lit) else person(1.2))
    val bob = look.phase.fold(0.0)(phase => -5 * abs(cos(Pi * phase)))
    val lift = if look.waiting then -10.0 else if look.active then bob else 0.0
    val stamp = Figure.Sprite(
      p((0.12, 0.2, 0.16)),
      Vector(
        Mark.Box((-5, -3.5 + lift, 10, 3.5), 1, Ink.StampFoot, None),
        Mark.Box((-1.6, -11 + lift, 3.2, 7.5), 1.6, Ink.StampHandle, None)
      )
    )
    val pivot = p((0.38, 0.24, 0.22))
    val reach = 0.58
    val tip = if look.active then p((0.38, 0.24 - reach * 0.34, 0.22 + reach * 0.94)) else p((0.38, 0.24 - reach, 0.22))
    Drawing(
      box(Material.Body, ((-0.36, 0), (-0.36, 0), (0, 0.5))) ++ front ++
        box(Material.Body, ((-0.4, 0.04), (-0.4, 0.04), (0.5, 0.55))) ++ Vector(decider) ++
        box(Material.Wood, ((0.02, 0.24), (0.1, 0.3), (0, 0.16))) ++
        Vector(level((0.16, 0), (0.06, 0.14, 0.18, 0.26), Ink.Paper), stamp) ++
        box(Material.Steel, ((0.35, 0.41), (0.21, 0.27), (0, 0.24))) ++
        Vector(rod((pivot, tip), 3.4, Ink.GateUnder), Figure.Rod((pivot, tip), 3.4, Ink.GateArm, Dash.Dashed)),
      (screenY(p((-0.18, -0.18, 0.55))) - 20).min(screenY(tip) - 6)
    )

  private def tray(look: Look): Drawing =
    val papers = (0 until min(4, look.count.max(0))).toVector.flatMap(k =>
      box(Material.Paper, ((0.02, 0.18), (0.12, 0.26), (0.19 + k * 0.02, 0.205 + k * 0.02)))
    )
    Drawing(
      box(Material.Body, ((-0.38, 0.38), (-0.38, -0.32), (0, 0.3))) ++
        Vector(leftWall(-0.32, (-0.3, 0.12, 0.3, 0.24), window(look.active || look.waiting))) ++
        Vector(Figure.Sprite(p((-0.12, 0.08, 0)), person(1.1))) ++
        box(Material.Wood, ((-0.05, 0.3), (0.05, 0.32), (0, 0.16))) ++
        box(Material.Steel, ((0.0, 0.2), (0.1, 0.28), (0.16, 0.19))) ++ papers,
      screenY(p((0, 0, 0.5))) - 10
    )

  private def clock(face: Span => P3, turning: Boolean, phase: Option[Double]): Vector[Figure] =
    val rim = (0 until 24).toVector.map(k => face((0.13 * cos(2 * Pi * k / 24), 0.78 + 0.13 * sin(2 * Pi * k / 24))))
    val angle = if turning then phase.fold(0.0)(value => -2 * Pi * value) else 0.0
    Vector(
      Figure.Face(rim, Ink.ClockFace),
      rod((face((0, 0.78)), face((0, 0.87))), 1.6, Ink.Hand),
      rod((face((0, 0.78)), face((0.07 * cos(angle), 0.78 + 0.07 * sin(angle)))), 1.6, Ink.Hand)
    )

  private def tower(look: Look): Drawing =
    val windows = Vector(0.16, 0.38).flatMap(z =>
      Vector(
        leftWall(0.2, (-0.06, z, 0.06, z + 0.12), window(look.active)),
        rightWall(0.2, (-0.06, z, 0.06, z + 0.12), window(look.active))
      )
    )
    Drawing(
      box(Material.Body, ((-0.2, 0.2), (-0.2, 0.2), (0, 0.96))) ++ windows ++
        Vector(leftWall(0.2, (-0.06, 0, 0.06, 0.1), Ink.Hole(Material.Body))) ++
        clock(at => p((at._1, 0.2, at._2)), turning = true, look.phase) ++
        clock(at => p((0.2, -at._1, at._2)), turning = false, look.phase) ++
        Vector(
          Figure.Face(Vector(p((-0.25, 0.25, 0.96)), p((0.25, 0.25, 0.96)), p((0, 0, 1.24))), Ink.Top(Material.Body)),
          Figure.Face(Vector(p((0.25, -0.25, 0.96)), p((0.25, 0.25, 0.96)), p((0, 0, 1.24))), Ink.Right(Material.Body))
        ),
      screenY(p((0, 0, 1.24))) - 10
    )

  private def workshop(look: Look): Drawing =
    val slats =
      Vector(0.06, 0.12, 0.18, 0.24).map(v => leftWall(0.34, (-0.2, v, 0.2, v + 0.012), Ink.Top(Material.Body)))
    val (mast, top) = spark(look, p((-0.3, -0.3, 0.42)))
    Drawing(
      box(Material.Body, ((-0.34, 0.34), (-0.34, 0.34), (0, 0.42))) ++
        Vector(leftWall(0.34, (-0.2, 0, 0.2, 0.3), Ink.Hole(Material.Body))) ++ slats ++
        Vector(
          leftWall(0.34, (0.24, 0.3, 0.3, 0.36), window(look.active)),
          rightWall(0.34, (-0.2, 0.2, -0.06, 0.32), window(look.active)),
          rightWall(0.34, (0.06, 0.2, 0.2, 0.32), window(look.active))
        ) ++ box(Material.Steel, ((-0.22, 0.22), (-0.02, 0.02), (0.42, 0.56))) ++ mast,
      top.min(screenY(p((0, 0, 0.56)))) - 14
    )

  def plot: Vector[Figure] =
    Vector(
      Figure.Face(Vector(p((-0.46, -0.46, 0)), p((0.46, -0.46, 0)), p((0.46, 0.46, 0)), p((-0.46, 0.46, 0))), Ink.Plot)
    )

  def flag(status: FloorView.Status, roof: Double): Vector[Figure] = status match
    case FloorView.Status.Issue =>
      Vector(
        Figure.Sprite(
          p((0, 0, 0)),
          Vector(
            Mark.Stroke(((40, roof + 22), (40, roof + 6)), 1.4, Ink.Mast),
            Mark.Poly(Vector((40, roof + 6), (51, roof + 10), (40, roof + 14)), Ink.Tape(FloorView.Status.Issue), None)
          )
        )
      )
    case FloorView.Status.Scheduled =>
      Vector(
        Figure.Sprite(
          p((0, 0, 0)),
          Vector(
            Mark.Stroke(((40, roof + 22), (40, roof + 6)), 1.4, Ink.Mast),
            Mark.Dot((46, roof + 10), 5, Ink.Tape(FloorView.Status.Scheduled))
          )
        )
      )
    case FloorView.Status.Working | FloorView.Status.Idle => Vector.empty

  def halfWidth(count: Int): Double = min(0.17, 0.1 + 0.03 * log10(1 + count.max(0)))

  private def point(i: Double)(j: Double): FloorLayout.Point = FloorLayout.Point(i = i, j = j)

  def tape(path: Vector[FloorLayout.Point], status: FloorView.Status, width: Double, phase: Option[Double]): Tape =
    val segments = path.zip(path.drop(1))
    val last = segments.size - 1
    val shift = status match
      case FloorView.Status.Working                                                    => phase.fold(0.0)(_ * arrows)
      case FloorView.Status.Scheduled | FloorView.Status.Issue | FloorView.Status.Idle => 0.0
    val drawn = segments.zipWithIndex.map { case ((a, b), k) =>
      val alongI = a.i != b.i
      val sign = if alongI then (b.i - a.i).sign else (b.j - a.j).sign
      val length = if alongI then abs(b.i - a.i) else abs(b.j - a.j)
      def map(at: Span): FloorLayout.Point =
        val (u, v) = at
        if alongI then point(a.i + sign * u)(a.j + v) else point(a.i + v)(a.j + sign * u)
      def window(corners: (Span, Span)): (FloorLayout.Point, FloorLayout.Point) =
        val (one, other) = (map(corners._1), map(corners._2))
        (point(one.i.min(other.i))(one.j.min(other.j)), point(one.i.max(other.i))(one.j.max(other.j)))
      val start = if k > 0 then -width else 0.0
      val end = if k < last then length + width else length
      val band = window(((start, -width), (end, width)))
      def clipped(points: Vector[FloorLayout.Point], ink: Ink): Option[Figure] =
        val kept = clip(points, band)
        Option.when(kept.size >= 3)(Figure.Face(kept.map(at => p((at.i, at.j, 0))), ink))
      val base = Figure.Face(rectangle(band), Ink.Tape(status))
      val stripes = steps((start - arrows - 2 * width, end + stripe, stripe)).flatMap(u =>
        val at = u + shift
        clipped(
          Vector(
            map((at, -width)),
            map((at + stripe / 2, -width)),
            map((at + stripe / 2 + 2 * width, width)),
            map((at + 2 * width, width))
          ),
          Ink.TapeDark(status)
        )
      )
      val chevrons = status match
        case FloorView.Status.Idle                                                          => Vector.empty
        case FloorView.Status.Working | FloorView.Status.Scheduled | FloorView.Status.Issue =>
          steps((start - arrows + 0.3, end, arrows)).flatMap { first =>
            val at = first + shift
            val height = width * 0.78
            clipped(
              Vector(map((at, -width)), map((at + 0.4, -width)), map((at + 0.4, width)), map((at, width))),
              Ink.Tape(status)
            ).toVector ++
              clipped(
                Vector(
                  map((at + 0.07, -height)),
                  map((at + 0.17, -height)),
                  map((at + 0.33, 0)),
                  map((at + 0.17, height)),
                  map((at + 0.07, height)),
                  map((at + 0.23, 0))
                ),
                Ink.TapeDark(status)
              ).toVector
          }
      val outline = rectangle(band)
      val edges = outline.zip(outline.drop(1) ++ outline.take(1)).map(span => rod(span, 1, Ink.TapeEdge))
      val stop = status match
        case FloorView.Status.Issue if k == last =>
          val bar = rectangle(window(((length - 0.2, -width * 1.5), (length - 0.1, width * 1.5))))
          Figure.Face(bar, Ink.StopBar) +: bar.zip(bar.drop(1) ++ bar.take(1)).map(span => rod(span, 1.5, Ink.StopEdge))
        case FloorView.Status.Issue | FloorView.Status.Working | FloorView.Status.Scheduled | FloorView.Status.Idle =>
          Vector.empty
      (length, map((length * 0.62, width + 0.12)), (base +: stripes) ++ chevrons ++ edges ++ stop)
    }
    val tag = drawn.maxByOption(_._1).map(_._2).orElse(path.headOption).getOrElse(point(0)(0))
    Tape(drawn.flatMap(_._3), tag)

  private def rectangle(window: (FloorLayout.Point, FloorLayout.Point)): Vector[P3] =
    val (low, high) = window
    Vector(p((low.i, low.j, 0)), p((high.i, low.j, 0)), p((high.i, high.j, 0)), p((low.i, high.j, 0)))

  enum Edge derives CanEqual:
    case ILow, IHigh, JLow, JHigh

  def clip(
      points: Vector[FloorLayout.Point],
      window: (FloorLayout.Point, FloorLayout.Point)
  ): Vector[FloorLayout.Point] =
    val (low, high) = window
    def inside(edge: Edge, at: FloorLayout.Point): Boolean = edge match
      case Edge.ILow  => at.i >= low.i
      case Edge.IHigh => at.i <= high.i
      case Edge.JLow  => at.j >= low.j
      case Edge.JHigh => at.j <= high.j
    def crossing(edge: Edge, span: (FloorLayout.Point, FloorLayout.Point)): FloorLayout.Point =
      val (from, to) = span
      def alongI(value: Double): FloorLayout.Point =
        val t = (value - from.i) / (to.i - from.i)
        point(value)(from.j + t * (to.j - from.j))
      def alongJ(value: Double): FloorLayout.Point =
        val t = (value - from.j) / (to.j - from.j)
        point(from.i + t * (to.i - from.i))(value)
      edge match
        case Edge.ILow  => alongI(low.i)
        case Edge.IHigh => alongI(high.i)
        case Edge.JLow  => alongJ(low.j)
        case Edge.JHigh => alongJ(high.j)
    Edge.values.foldLeft(points) { (polygon, edge) =>
      polygon.indices.toVector.flatMap { index =>
        val current = polygon(index)
        val previous = polygon((index + polygon.size - 1) % polygon.size)
        (inside(edge, previous), inside(edge, current)) match
          case (true, true)   => Vector(current)
          case (true, false)  => Vector(crossing(edge, (previous, current)))
          case (false, true)  => Vector(crossing(edge, (previous, current)), current)
          case (false, false) => Vector.empty
      }
    }
