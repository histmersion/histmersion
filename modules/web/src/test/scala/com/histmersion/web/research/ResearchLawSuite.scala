package com.histmersion
package web.research

import api.automation.goals.Goal
import api.automation.worklists.{QueueImported, QueueItem}
import api.kernel.creator.Creation
import api.settings.instance.UiConfig
import kernel.boundary.dom.DomValue
import web.kernel.route.{Addressed, Hashed}
import web.shell.Route
import web.windows.{UiState, WindowKey}

import munit.FunSuite
import org.scalacheck.{Gen, Prop, Test}

final class ResearchLawSuite extends FunSuite:
  private def holds(property: Prop): Unit =
    val result = Test.check(Test.Parameters.default.withMinSuccessfulTests(300), property)
    assert(result.passed, result.status.toString)

  private def goal(slug: String, parent: Option[String]): Goal =
    val at = summon[DomValue[Goal.At]].read("2026-12-20T00:00:00Z").toOption.get
    Goal(
      slug = summon[DomValue[Goal.Slug]].read(slug).toOption.get,
      title = Goal.Title("A question"),
      status = Goal.Status("planned"),
      notes = None,
      tags = Vector.empty,
      regions = Vector.empty,
      periodStart = None,
      periodEnd = None,
      parentSlug = parent.flatMap(summon[DomValue[Goal.Slug]].read(_).toOption),
      updatedAt = at,
      creator = Creation(Creation.Kind.Manual, None, None, None, None, None),
      createdAt = at
    )

  private val forest: Gen[Vector[Goal]] = Gen.choose(0, 40).flatMap { size =>
    Gen.listOfN(size, Gen.option(Gen.choose(0, size))).map { parents =>
      parents.zipWithIndex.map((parent, index) => goal(s"g$index", parent.map(n => s"g$n"))).toVector
    }
  }

  test("the goal tree has a total deterministic order even with orphans, self parents and cycles"):
    holds(Prop.forAll(forest) { goals =>
      val rows = GoalTree.ordered(goals)
      val slugs = rows.map(_.goal.slug)
      slugs.size == goals.size && slugs.distinct == slugs &&
      GoalTree.ordered(goals.reverse).map(_.goal.slug) == slugs
    })

  test("roots and siblings are slug ordered, children follow their parent"):
    val rows = GoalTree.ordered(Vector(goal("b", None), goal("c", Some("a")), goal("a", None)))
    assertEquals(rows.map(_.goal.slug), Vector(Goal.Slug("a"), Goal.Slug("c"), Goal.Slug("b")))
    assertEquals(
      rows.map(_.depth),
      Vector(GoalTree.Depth.root, GoalTree.Depth.below(GoalTree.Depth.root), GoalTree.Depth.root)
    )

  test("list choices and item links round trip in the same hash as Explore and the windows"):
    holds(Prop.forAll(Gen.alphaNumStr, Gen.posNum[Int], Gen.oneOf(ListState.Kind.values.toVector)) { (slug, id, kind) =>
      val state = UiState.none
        .showing(Vector(WindowKey.Goals))
        .listing(_ =>
          ListState(
            done = Set.empty,
            goal = Option.when(slug.nonEmpty)(summon[DomValue[Goal.Slug]].read(slug).toOption).flatten,
            target = summon[DomValue[QueueItem.Id]].read(id.toString).toOption,
            query = ListState.Query.read("bronze & iron / 🏺")
          )
            .including(kind, true)
        )
      val hashed = summon[Hashed[UiState]]
      hashed.state(Hashed.entries(Hashed.fragment(hashed.entries(state)))) == state &&
      state.filtered(identity).choosing(state.tab).lists == state.lists
    })

  test("unreadable list state is dropped, an item target clears a hiding query"):
    val hashed = summon[Hashed[ListState]]
    assertEquals(hashed.state(Hashed.entries("item=bad&listGoal=&listQ=%20&tasksDone=no")), ListState.none)
    assertEquals(ListState.none.searching(ListState.Query.read("hidden")).pointing(QueueItem.Id(2)).query, None)

  test("paging appends without moving a row already shown and is independent of page size"):
    holds(Prop.forAll(Gen.listOf(Gen.alphaStr), Gen.choose(1, 25)) { (values, size) =>
      val rows = values.toVector
      val count = summon[DomValue[UiConfig.Rows]].read(size.toString).toOption.get
      val configured = ListPage.Size.configured(count)
      val first = ListPage.first(rows, configured)
      val next = first.more(configured)
      val last = values.foldLeft(first)((page, _) => page.more(configured))
      next.shown.take(first.shown.size) == first.shown && last.shown == rows && last.remaining.isEmpty
    })

  test("goal and worklog routes round trip, including escaped goal slugs"):
    val addressed = summon[Addressed[Route]]
    Vector(Route.Worklog, Route.GoalPage(Goal.Slug("bronze & iron/🏺"))).foreach { route =>
      assertEquals(addressed.route(Addressed.segments(Addressed.pathname(addressed.path(route)))), Some(route))
      assertEquals(route.tab, Some(Route.Tab.Research))
    }

  private def listed(id: Int, topic: Option[String]): Lists.Row =
    Lists.Row(
      QueueItem(
        id = summon[DomValue[QueueItem.Id]].read(id.toString).toOption.get,
        list = QueueImported.List("tasks"),
        text = QueueItem.Text("Read the source"),
        topic = topic.flatMap(summon[DomValue[QueueItem.Topic]].read(_).toOption),
        status = QueueItem.Status("open"),
        reason = None,
        createdAt = None,
        doneAt = None,
        goal = None,
        createdBy = None,
        closedBy = None,
        creator = None,
        actor = None
      ),
      Vector.empty,
      None,
      Lists.Group.Following
    )

  test("list order is total and stable under input permutations, ties and repeated identifiers"):
    holds(Prop.forAll(Gen.listOf(Gen.option(Gen.oneOf("2026-12-19", "2026-12-20", "Bronze Age")))) { topics =>
      val rows = topics.zipWithIndex.map((topic, id) => listed(id, topic)).toVector
      ListState.Kind.values.forall { kind =>
        val ordered = Lists.ordered(kind, rows)
        val ids = ordered.map(_.item.id)
        ids.distinct.size == rows.size && ids == Lists.ordered(kind, rows.reverse).map(_.item.id) &&
        ids == Lists.ordered(kind, rows ++ rows).map(_.item.id) &&
        Lists.ordered(kind, ordered).map(row => (row.item.id, row.group)) == ordered.map(row =>
          (row.item.id, row.group)
        )
      }
    })

  test("list filtering keeps order and gives each remaining topic one heading"):
    val rows = Lists.ordered(
      ListState.Kind.Tasks,
      Vector(listed(1, Some("Bronze")), listed(2, Some("Iron")), listed(3, Some("Bronze")))
    )
    val filtered = Lists.filtered(rows, ListState.none.searching(ListState.Query.read("bronze")))
    assertEquals(filtered.map(_.item.id), Vector(QueueItem.Id(1), QueueItem.Id(3)))
    assertEquals(filtered.map(_.group), Vector(Lists.Group.First, Lists.Group.Following))
    val targeted =
      Lists.filtered(rows, ListState(Set.empty, None, Some(QueueItem.Id(2)), ListState.Query.read("missing")))
    assertEquals(targeted.map(_.item.id), Vector(QueueItem.Id(2)))
    ListState.Kind.values.foreach(kind => assertEquals(ListState.Kind.read(kind.wire), Some(kind)))
    assertEquals(ListState.Kind.read("unknown"), None)

  test("a requested item forces all rows while ordinary lists keep the done switch"):
    assertEquals(Lists.all(ListState.Kind.Tasks, ListState.none), QueueItem.All(false))
    assertEquals(
      Lists.all(ListState.Kind.Tasks, ListState.none.including(ListState.Kind.Tasks, true)),
      QueueItem.All(true)
    )
    assertEquals(Lists.all(ListState.Kind.Acquire, ListState.none.pointing(QueueItem.Id(1))), QueueItem.All(true))
    assertEquals(Lists.all(ListState.Kind.Log, ListState.none), QueueItem.All(true))

  test("DOM lifting round trips the goal's instants and decimal budget without losing precision"):
    val instant = summon[DomValue[Goal.At]]
    val budget = summon[DomValue[Goal.Budget]]
    Vector("2026-12-20T00:00:00Z", "2026-12-20T01:02:03.123456789Z").foreach { text =>
      assertEquals(instant.read(text).map(instant.write), Right(text))
    }
    Vector("0", "0.0000001", "12345678901234567890.123456789").foreach { text =>
      assertEquals(budget.read(text).flatMap(value => budget.read(budget.write(value))), budget.read(text))
    }
    assert(instant.read("yesterday").isLeft)
    assert(budget.read("many").isLeft)
