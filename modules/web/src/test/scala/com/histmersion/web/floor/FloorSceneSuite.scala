package com.histmersion
package web.floor

import api.automation.floor.FloorView
import kernel.boundary.dom.DomValue

import munit.FunSuite

final class FloorSceneSuite extends FunSuite:
  private def id(name: String): FloorView.Id =
    summon[DomValue[FloorView.Id]].read(name).fold(refusal => fail(refusal.toString), identity)

  private def card(label: String): FloorView.Card =
    FloorView.Card(
      label = summon[DomValue[FloorView.Text]].read(label).fold(refusal => fail(refusal.toString), identity),
      reason = FloorView.Text("next in line"),
      waitedMinutes = Some(FloorView.Minutes(90L))
    )

  private def node(name: String, queued: FloorView.Count, running: FloorView.Count): FloorView.Node =
    FloorView.Node(
      id = id(name),
      label = FloorView.Text("a station"),
      family = FloorView.Family.Agent,
      building = FloorView.Building.Board,
      models = FloorView.Flag(literal = true),
      decider = None,
      status = FloorView.Status.Idle,
      reason = None,
      queued = queued,
      running = running,
      cards = Vector(card("first"), card("second"), card("third"), card("fourth"), card("fifth")),
      sign = FloorView.Text("12 waiting"),
      opens = FloorView.Opens.Runs
    )

  private def line(ends: (String, String), status: FloorView.Status): FloorView.Line =
    FloorView.Line(
      from = id(ends._1),
      to = id(ends._2),
      status = status,
      reason = Some(FloorView.Text("planner chain below its plan floor; frees about 06:00")),
      handler = FloorView.Text("you"),
      count = FloorView.Count(12)
    )

  private def view(status: FloorView.Status, running: FloorView.Count): FloorView =
    FloorView(
      mode = FloorView.Text("live"),
      draining = FloorView.Flag(literal = false),
      nodes = Vector(
        node("left", queued = FloorView.Count(12), running = running),
        node("right", queued = FloorView.Count(12), running = FloorView.Count(0)),
        node("below", queued = FloorView.Count(0), running = FloorView.Count(0))
      ),
      lines = Vector(line(("left", "right"), status), line(("left", "below"), FloorView.Status.Idle))
    )

  private def scene(floor: FloorView, shown: Int): FloorScene =
    FloorScene.of(floor, FloorLayout.of(floor.nodes, floor.lines), None, shown, None)

  test("a station shows at most the configured number of queue cards, with the rest as +N"):
    val left = scene(view(FloorView.Status.Idle, FloorView.Count(0)), 3).stations.find(_.id == id("left")).get
    assertEquals(left.cards, Vector("first", "second", "third"))
    assertEquals(left.more, Some("+9"))

  test("a stopped or scheduled pipe carries its reason as a short tag; a working or idle one carries none"):
    FloorView.Status.values.foreach { status =>
      val tape = scene(view(status, FloorView.Count(0)), 3).tapes.find(_.to == id("right")).get
      val tagged = status == FloorView.Status.Issue || status == FloorView.Status.Scheduled
      assertEquals(tape.tag.isDefined, tagged, status.toString)
      assert(tape.tag.forall(_.length <= 34), tape.tag)
    }

  test("the floor moves only while something works: a working pipe or a running station"):
    assert(!scene(view(FloorView.Status.Issue, FloorView.Count(0)), 3).moving)
    assert(scene(view(FloorView.Status.Working, FloorView.Count(0)), 3).moving)
    assert(scene(view(FloorView.Status.Idle, FloorView.Count(1)), 3).moving)

  test("the arrow keys follow the pipes: right goes downstream, left upstream, up and down stay in the layer"):
    val floor = view(FloorView.Status.Working, FloorView.Count(0))
    val layout = FloorLayout.of(floor.nodes, floor.lines)
    val left = FloorLayout.Stop.Station(id("left"))
    val downstream = FloorPanel.step(left, "ArrowRight", (floor, layout))
    assert(
      downstream.exists(stop =>
        stop == FloorLayout.Stop.Station(id("below")) || stop == FloorLayout.Stop.Station(id("right"))
      )
    )
    assertEquals(downstream.flatMap(FloorPanel.step(_, "ArrowLeft", (floor, layout))), Some(left))
    val within = downstream
      .flatMap(FloorPanel.step(_, "ArrowDown", (floor, layout)))
      .orElse(downstream.flatMap(FloorPanel.step(_, "ArrowUp", (floor, layout))))
    assert(within.exists(stop => stop != left && downstream.forall(_ != stop)), within)
    assertEquals(FloorPanel.step(left, "ArrowLeft", (floor, layout)), None)
    assertEquals(FloorPanel.step(left, "q", (floor, layout)), None)

  test("every building and every pipe that is not idle has a button with a spoken name, in focus order"):
    val floor = view(FloorView.Status.Issue, FloorView.Count(0))
    val proxies = FloorPanel.proxies((floor, FloorLayout.of(floor.nodes, floor.lines)))
    assertEquals(proxies.map(_.stop).collect { case stop @ FloorLayout.Stop.Station(_) => stop }.size, 3)
    assertEquals(proxies.map(_.stop).collect { case stop @ FloorLayout.Stop.Pipe(_, _) => stop }.size, 1)
    assert(proxies.exists(_.label.contains("stopped, planner chain below its plan floor")), proxies.map(_.label))

  test("ages read in minutes, hours or days"):
    assertEquals(FloorPanel.age(FloorView.Minutes(25L)), "25 min")
    assertEquals(FloorPanel.age(FloorView.Minutes(300L)), "5 h")
    assertEquals(FloorPanel.age(FloorView.Minutes(60L * 24 * 26)), "26 d")
