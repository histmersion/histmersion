package com.histmersion
package web.floor

import api.automation.floor.FloorView
import kernel.boundary.dom.DomValue

import scala.annotation.tailrec

final case class FloorLayout(
    cells: Vector[FloorLayout.Placed],
    routes: Vector[FloorLayout.Route],
    order: Vector[FloorLayout.Stop]
) derives CanEqual:
  def cell(id: FloorView.Id): Option[FloorLayout.Cell] = cells.find(_.id == id).map(_.cell)

  def bounds: FloorLayout.Bounds =
    val points = cells.map(placed => FloorLayout.Point(i = placed.cell.i.toDouble, j = placed.cell.j.toDouble)) ++
      routes.flatMap(_.points)
    FloorLayout.Bounds(
      low =
        FloorLayout.Point(i = points.map(_.i).minOption.getOrElse(0.0), j = points.map(_.j).minOption.getOrElse(0.0)),
      high =
        FloorLayout.Point(i = points.map(_.i).maxOption.getOrElse(0.0), j = points.map(_.j).maxOption.getOrElse(0.0))
    )

object FloorLayout:
  type Edge = (FloorView.Id, FloorView.Id)

  final case class Cell(i: Int, j: Int) derives CanEqual

  final case class Point(i: Double, j: Double) derives CanEqual

  final case class Placed(id: FloorView.Id, cell: Cell, layer: Int, row: Int) derives CanEqual

  final case class Route(from: FloorView.Id, to: FloorView.Id, points: Vector[Point], back: Boolean) derives CanEqual:
    def segments: Vector[(Point, Point)] = points.zip(points.drop(1))

  final case class Bounds(low: Point, high: Point) derives CanEqual

  final case class Shape(stations: Vector[FloorView.Id], desks: Vector[FloorView.Id], edges: Vector[Edge])
      derives CanEqual

  enum Stop derives CanEqual:
    case Station(id: FloorView.Id)
    case Pipe(from: FloorView.Id, to: FloorView.Id)

  enum Axis derives CanEqual:
    case I, J

  val layerStep: Int = 3
  val rowStep: Int = 4
  val port: Double = 0.46
  val gap: Double = 1.5

  private def key(id: FloorView.Id): String = summon[DomValue[FloorView.Id]].write(id)

  def shape(nodes: Vector[FloorView.Node], lines: Vector[FloorView.Line]): Shape =
    val sorted = nodes.distinctBy(_.id).sortBy(node => key(node.id))
    val (controls, working) = sorted.partition(_.family == FloorView.Family.Control)
    val known = working.map(_.id).toSet
    Shape(
      stations = working.map(_.id),
      desks = controls.map(_.id),
      edges = lines
        .map(line => (line.from, line.to))
        .distinct
        .filter((from, to) => known.contains(from) && known.contains(to) && from != to)
        .sortBy((from, to) => (key(from), key(to)))
    )

  def of(nodes: Vector[FloorView.Node], lines: Vector[FloorView.Line]): FloorLayout = of(shape(nodes, lines))

  def of(shape: Shape): FloorLayout =
    val ids = shape.stations
    val edges = shape.edges
    val back = backEdges(ids, edges)
    val forward = edges.filterNot(back.contains)
    val layers = layered(ids, forward)
    val rows = ordered(ids, forward, layers)
    val placed = ids.map(id =>
      val layer = layers(id)
      val row = rows(id)
      Placed(id, Cell(i = layer * layerStep, j = row * rowStep), layer = layer, row = row)
    ) ++ shape.desks.zipWithIndex.map((id, index) =>
      Placed(id, Cell(i = index * layerStep, j = -2 * rowStep), layer = index, row = -2)
    )
    val at = placed.map(entry => entry.id -> entry.cell).toMap
    val routes = edges.flatMap((from, to) =>
      for
        start <- at.get(from)
        end <- at.get(to)
      yield
        val backward = back.contains((from, to))
        Route(from = from, to = to, points = route((start, end), backward), back = backward)
    )
    FloorLayout(placed, routes, stops(placed, edges))

  def backEdges(ids: Vector[FloorView.Id], edges: Vector[Edge]): Set[Edge] =
    val out = edges.groupMap(_._1)(_._2)
    def next(id: FloorView.Id): List[FloorView.Id] = out.getOrElse(id, Vector.empty).toList
    @tailrec def walk(
        stack: List[(FloorView.Id, List[FloorView.Id])],
        path: Set[FloorView.Id],
        seen: Set[FloorView.Id],
        found: Set[Edge]
    ): (Set[FloorView.Id], Set[Edge]) =
      stack match
        case Nil                         => (seen, found)
        case (node, Nil) :: rest         => walk(rest, path = path - node, seen = seen, found = found)
        case (node, to :: later) :: rest =>
          val resumed = (node, later) :: rest
          if path.contains(to) then walk(resumed, path = path, seen = seen, found = found + ((node, to)))
          else if seen.contains(to) then walk(resumed, path = path, seen = seen, found = found)
          else walk((to, next(to)) :: resumed, path = path + to, seen = seen + to, found = found)
    @tailrec def roots(rest: List[FloorView.Id], seen: Set[FloorView.Id], found: Set[Edge]): Set[Edge] =
      rest match
        case Nil                              => found
        case id :: later if seen.contains(id) => roots(later, seen, found)
        case id :: later                      =>
          val (visited, more) = walk(List((id, next(id))), path = Set(id), seen = seen + id, found = found)
          roots(later, visited, more)
    roots(ids.toList, Set.empty, Set.empty)

  def layered(ids: Vector[FloorView.Id], forward: Vector[Edge]): Map[FloorView.Id, Int] =
    val into = forward.groupMap(_._2)(_._1)
    val outOf = forward.groupMap(_._1)(_._2)
    val topological = topo(ids, forward)
    val longest = topological.foldLeft(Map.empty[FloorView.Id, Int]) { (layers, id) =>
      layers.updated(id, into.getOrElse(id, Vector.empty).flatMap(layers.get).map(_ + 1).maxOption.getOrElse(0))
    }
    topological.reverse.foldLeft(longest) { (layers, id) =>
      outOf.getOrElse(id, Vector.empty).flatMap(layers.get).minOption match
        case Some(earliest) if into.getOrElse(id, Vector.empty).isEmpty => layers.updated(id, (earliest - 1).max(0))
        case Some(_) | None                                             => layers
    }

  private def topo(ids: Vector[FloorView.Id], forward: Vector[Edge]): Vector[FloorView.Id] =
    @tailrec def loop(done: Vector[FloorView.Id], left: Vector[FloorView.Id]): Vector[FloorView.Id] =
      if left.isEmpty then done
      else
        val placed = done.toSet
        val ready = left.filter(id => forward.forall((from, to) => to != id || placed.contains(from)))
        if ready.isEmpty then done ++ left
        else loop(done = done ++ ready, left = left.filterNot(ready.contains))
    loop(done = Vector.empty, left = ids)

  def ordered(
      ids: Vector[FloorView.Id],
      forward: Vector[Edge],
      layers: Map[FloorView.Id, Int]
  ): Map[FloorView.Id, Int] =
    val byLayer = ids.groupBy(layers).toVector.sortBy(_._1)
    val initial = byLayer.toMap
    def positions(arrangement: Map[Int, Vector[FloorView.Id]]): Map[FloorView.Id, Int] =
      arrangement.values.flatMap(_.zipWithIndex).toMap
    def sweep(arrangement: Map[Int, Vector[FloorView.Id]], downward: Boolean): Map[Int, Vector[FloorView.Id]] =
      val order = if downward then byLayer.map(_._1) else byLayer.map(_._1).reverse
      order.foldLeft(arrangement) { (current, layer) =>
        val at = positions(current)
        val members = current.getOrElse(layer, Vector.empty)
        def neighbours(id: FloorView.Id): Vector[FloorView.Id] =
          if downward then forward.collect { case (from, to) if to == id && layers(from) < layer => from }
          else forward.collect { case (from, to) if from == id && layers(to) > layer => to }
        val weighted = members.zipWithIndex.map((id, index) =>
          val around = neighbours(id).flatMap(at.get)
          (id, if around.isEmpty then index.toDouble else around.sum.toDouble / around.size)
        )
        current.updated(layer, weighted.sortBy((id, weight) => (weight, key(id))).map(_._1))
      }
    def crossed(arrangement: Map[Int, Vector[FloorView.Id]]): Int =
      crossings(forward, rows = positions(arrangement), layers = layers)
    @tailrec def rounds(
        left: Int,
        current: Map[Int, Vector[FloorView.Id]],
        best: Map[Int, Vector[FloorView.Id]]
    ): Map[Int, Vector[FloorView.Id]] =
      if left <= 0 then best
      else
        val next = sweep(sweep(current, downward = true), downward = false)
        rounds(left - 1, current = next, best = if crossed(next) < crossed(best) then next else best)
    positions(rounds(8, current = initial, best = initial))

  def crossings(forward: Vector[Edge], rows: Map[FloorView.Id, Int], layers: Map[FloorView.Id, Int]): Int =
    val spans = forward.flatMap((from, to) =>
      for
        a <- rows.get(from)
        b <- rows.get(to)
        la <- layers.get(from)
        lb <- layers.get(to)
      yield (la, a, lb, b)
    )
    spans.indices
      .flatMap(first => (first + 1 until spans.size).map(second => (spans(first), spans(second))))
      .count { case ((la, a, lb, b), (lc, c, ld, d)) => la < ld && lc < lb && (a - c).sign * (b - d).sign < 0 }

  private def at(i: Double)(j: Double): Point = Point(i = i, j = j)

  def route(span: (Cell, Cell), back: Boolean): Vector[Point] =
    val (from, to) = span
    val start = at(from.i + port)(from.j.toDouble)
    val end = at(to.i - port)(to.j.toDouble)
    val leave = from.i + gap
    val enter = to.i - gap
    val raw =
      if back then Vector(start, at(leave)(from.j), at(leave)(-gap), at(enter)(-gap), at(enter)(to.j), end)
      else if to.j == from.j && to.i - from.i == layerStep then Vector(start, end)
      else if to.i - from.i == layerStep then Vector(start, at(leave)(from.j), at(leave)(to.j), end)
      else
        val lane = if to.j >= from.j then to.j - gap else to.j + gap
        Vector(start, at(leave)(from.j), at(leave)(lane), at(enter)(lane), at(enter)(to.j), end)
    simplified(raw)

  def simplified(points: Vector[Point]): Vector[Point] =
    val distinct = points.foldLeft(Vector.empty[Point])((kept, point) =>
      if kept.lastOption.contains(point) then kept else kept :+ point
    )
    distinct.indices
      .filter(index =>
        index == 0 || index == distinct.size - 1 ||
          axis((distinct(index - 1), distinct(index))) != axis((distinct(index), distinct(index + 1)))
      )
      .map(distinct)
      .toVector

  def axis(segment: (Point, Point)): Option[Axis] =
    val (from, to) = segment
    if from.j == to.j && from.i != to.i then Some(Axis.I)
    else if from.i == to.i && from.j != to.j then Some(Axis.J)
    else None

  private def stops(placed: Vector[Placed], edges: Vector[Edge]): Vector[Stop] =
    placed
      .sortBy(entry => (entry.row < 0, entry.layer, entry.row, key(entry.id)))
      .flatMap(entry =>
        Stop.Station(entry.id) +: edges.collect {
          case (from, to) if from == entry.id => Stop.Pipe(from = from, to = to)
        }
      )

  final case class Iso(cell: Double, height: Double):
    def screen(point: (Double, Double, Double)): (Double, Double) =
      val (i, j, z) = point
      ((i - j) * cell / 2, (i + j) * cell / 4 - z * height)
