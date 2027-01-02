package com.histmersion
package web.floor

import api.automation.floor.FloorView
import kernel.boundary.dom.DomValue

import munit.FunSuite
import org.scalacheck.{Gen, Prop, Test}

import scala.math.abs
import scala.util.Random

final class FloorLayoutLawSuite extends FunSuite:
  private def holds(property: Prop): Unit =
    val result = Test.check(Test.Parameters.default.withMinSuccessfulTests(200), property)
    assert(result.passed, result.status.toString)

  private def id(index: Int): FloorView.Id =
    summon[DomValue[FloorView.Id]].read(s"node-$index").fold(refusal => fail(refusal.toString), identity)

  private def node(index: Int, family: FloorView.Family, status: FloorView.Status): FloorView.Node =
    FloorView.Node(
      id = id(index),
      label = FloorView.Text("a node"),
      family = family,
      building = FloorView.Building.Workshop,
      models = FloorView.Flag(literal = false),
      decider = None,
      status = status,
      reason = None,
      queued = FloorView.Count(0),
      running = FloorView.Count(0),
      cards = Vector.empty,
      sign = FloorView.Text("idle"),
      opens = FloorView.Opens.Runs
    )

  private def line(ends: (Int, Int), status: FloorView.Status): FloorView.Line =
    FloorView.Line(
      from = id(ends._1),
      to = id(ends._2),
      status = status,
      reason = None,
      handler = FloorView.Text("automatic"),
      count = FloorView.Count(0)
    )

  final private case class Floor(nodes: Vector[FloorView.Node], lines: Vector[FloorView.Line])

  private val floors: Gen[Floor] =
    for
      total <- Gen.choose(1, 14)
      desks <- Gen.choose(0, 2)
      pairs <- Gen.listOf(Gen.zip(Gen.choose(0, total - 1), Gen.choose(0, total - 1)))
    yield Floor(
      nodes = (0 until total).toVector.map(index => node(index, FloorView.Family.Agent, FloorView.Status.Idle)) ++
        (0 until desks).toVector.map(index => node(total + index, FloorView.Family.Control, FloorView.Status.Idle)),
      lines = pairs.toVector.map(ends => line(ends, FloorView.Status.Idle))
    )

  private val statuses: Gen[FloorView.Status] = Gen.oneOf(FloorView.Status.values.toVector)

  private def inside(point: FloorLayout.Point, cell: FloorLayout.Cell): Boolean =
    point.i > cell.i - 0.5 && point.i < cell.i + 0.5 && point.j > cell.j - 0.5 && point.j < cell.j + 0.5

  private def crosses(segment: (FloorLayout.Point, FloorLayout.Point), cell: FloorLayout.Cell): Boolean =
    val (from, to) = segment
    (0 to 40).exists(step =>
      val t = step / 40.0
      inside(FloorLayout.Point(i = from.i + (to.i - from.i) * t, j = from.j + (to.j - from.j) * t), cell)
    )

  test("the layout does not depend on the order the nodes and lines come in"):
    holds(Prop.forAll(floors, Gen.long) { (floor, seed) =>
      val random = Random(seed)
      FloorLayout.of(random.shuffle(floor.nodes), random.shuffle(floor.lines)) == FloorLayout.of(
        floor.nodes,
        floor.lines
      )
    })

  test("no two buildings share a cell"):
    holds(Prop.forAll(floors) { floor =>
      val cells = FloorLayout.of(floor.nodes, floor.lines).cells.map(_.cell)
      cells.distinct.size == cells.size
    })

  test("every line that is not a return goes forward, from a lower layer to a higher one"):
    holds(Prop.forAll(floors) { floor =>
      val layout = FloorLayout.of(floor.nodes, floor.lines)
      layout.routes
        .filterNot(_.back)
        .forall(route =>
          (for
            from <- layout.cell(route.from)
            to <- layout.cell(route.to)
          yield to.i > from.i).getOrElse(false)
        )
    })

  test("every route runs along the grid's axes only, and consecutive segments turn"):
    holds(Prop.forAll(floors) { floor =>
      FloorLayout.of(floor.nodes, floor.lines).routes.forall { route =>
        val axes = route.segments.map(FloorLayout.axis)
        axes.forall(_.isDefined) && axes.zip(axes.drop(1)).forall((one, other) => one != other)
      }
    })

  test("a route leaves its building and enters the next through their ports"):
    holds(Prop.forAll(floors) { floor =>
      val layout = FloorLayout.of(floor.nodes, floor.lines)
      layout.routes.forall(route =>
        (for
          from <- layout.cell(route.from)
          to <- layout.cell(route.to)
          first <- route.points.headOption
          last <- route.points.lastOption
        yield first == FloorLayout.Point(i = from.i + FloorLayout.port, j = from.j.toDouble) &&
          last == FloorLayout.Point(i = to.i - FloorLayout.port, j = to.j.toDouble)).getOrElse(false)
      )
    })

  test("no route crosses the plot of a building it does not join"):
    holds(Prop.forAll(floors) { floor =>
      val layout = FloorLayout.of(floor.nodes, floor.lines)
      layout.routes.forall(route =>
        layout.cells
          .filterNot(placed => placed.id == route.from || placed.id == route.to)
          .forall(placed => route.segments.forall(segment => !crosses(segment, placed.cell)))
      )
    })

  test("the crossing reduction never leaves more crossings than the arrangement it starts from"):
    holds(Prop.forAll(floors) { floor =>
      val shape = FloorLayout.shape(floor.nodes, floor.lines)
      val back = FloorLayout.backEdges(shape.stations, shape.edges)
      val forward = shape.edges.filterNot(back.contains)
      val layers = FloorLayout.layered(shape.stations, forward)
      val start = shape.stations.groupBy(layers).values.flatMap(_.zipWithIndex).toMap
      val ordered = FloorLayout.ordered(shape.stations, forward, layers)
      FloorLayout.crossings(forward, rows = ordered, layers = layers) <=
        FloorLayout.crossings(forward, rows = start, layers = layers)
    })

  test("the live state never moves a building: statuses and queues take no part in the layout"):
    holds(Prop.forAll(floors, Gen.listOf(statuses)) { (floor, changes) =>
      val restated = Floor(
        nodes = floor.nodes.zipWithIndex.map { (each, index) =>
          FloorView.Node(
            id = each.id,
            label = FloorView.Text("another label"),
            family = each.family,
            building = FloorView.Building.Radar,
            models = FloorView.Flag(literal = true),
            decider = Some(FloorView.Decider.You),
            status = changes.lift(index).getOrElse(FloorView.Status.Working),
            reason = Some(FloorView.Text("a reason")),
            queued = FloorView.Count(12),
            running = FloorView.Count(2),
            cards = Vector.empty,
            sign = FloorView.Text("2 running"),
            opens = FloorView.Opens.Approvals
          )
        },
        lines = floor.lines.map(each =>
          FloorView.Line(
            from = each.from,
            to = each.to,
            status = FloorView.Status.Issue,
            reason = Some(FloorView.Text("stuck")),
            handler = FloorView.Text("you"),
            count = FloorView.Count(40)
          )
        )
      )
      FloorLayout.of(restated.nodes, restated.lines) == FloorLayout.of(floor.nodes, floor.lines)
    })

  test("a cycle is drawn with one return line along the floor's back edge, and the rest go forward"):
    val nodes = Vector(0, 1, 2).map(node(_, FloorView.Family.Agent, FloorView.Status.Idle))
    val lines = Vector((0, 1), (1, 2), (2, 0)).map(ends => line(ends, FloorView.Status.Idle))
    val layout = FloorLayout.of(nodes, lines)
    assertEquals(layout.routes.count(_.back), 1)
    assert(layout.routes.filter(_.back).forall(_.points.exists(_.j == -FloorLayout.gap)))

  test("the control desks stand in their own strip behind the floor"):
    val nodes = Vector(
      node(0, FloorView.Family.Agent, FloorView.Status.Idle),
      node(1, FloorView.Family.Control, FloorView.Status.Idle)
    )
    val layout = FloorLayout.of(nodes, Vector.empty)
    assert(layout.cell(id(1)).exists(_.j < 0))
    assert(layout.cell(id(0)).exists(_.j >= 0))

  test("the projection is 2:1 dimetric: a step along i or j falls at half the slope of the screen"):
    holds(Prop.forAll(Gen.choose(40.0, 200.0), Gen.choose(-20, 20), Gen.choose(-20, 20)) { (cell, i, j) =>
      val iso = FloorLayout.Iso(cell = cell, height = cell / 2)
      val (x0, y0) = iso.screen((i.toDouble, j.toDouble, 0))
      val (xi, yi) = iso.screen((i + 1.0, j.toDouble, 0))
      val (xj, yj) = iso.screen((i.toDouble, j + 1.0, 0))
      val (xz, yz) = iso.screen((i.toDouble, j.toDouble, 1))
      val close = (a: Double, b: Double) => abs(a - b) < 1e-9
      close((yi - y0) / (xi - x0), 0.5) && close((yj - y0) / (xj - x0), -0.5) && close(xz, x0) && close(
        y0 - yz,
        cell / 2
      )
    })

  test("the focus order visits every building once, layer by layer, each followed by the pipes leaving it"):
    holds(Prop.forAll(floors) { floor =>
      val layout = FloorLayout.of(floor.nodes, floor.lines)
      val stations = layout.order.collect { case FloorLayout.Stop.Station(each) => each }
      val layers = stations.flatMap(each => layout.cells.find(_.id == each)).filter(_.row >= 0).map(_.layer)
      stations.distinct.size == layout.cells.size && layers == layers.sorted &&
      layout.order.zipWithIndex.forall {
        case (FloorLayout.Stop.Pipe(from, _), index) =>
          layout.order.take(index).lastIndexWhere {
            case FloorLayout.Stop.Station(_) => true
            case FloorLayout.Stop.Pipe(_, _) => false
          } match
            case -1       => false
            case position => layout.order(position) == FloorLayout.Stop.Station(from)
        case (FloorLayout.Stop.Station(_), _) => true
      }
    })
