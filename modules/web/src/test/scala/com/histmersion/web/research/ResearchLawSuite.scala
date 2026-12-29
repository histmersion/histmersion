package com.histmersion
package web.research

import api.automation.goals.Goal
import api.automation.managers.ManagerInfo
import api.automation.worklists.{QueueImported, QueueItem}
import api.kernel.creator.Creation
import api.library.Citekey
import api.library.acquisition.{Rechecked, Worklist}
import api.library.search.Search
import api.settings.instance.UiConfig
import kernel.boundary.dom.DomValue
import web.activity.Activity
import web.explore.Filter
import web.kernel.route.{Addressed, Hashed}
import web.shell.Route
import web.windows.{UiState, WindowKey}

import com.github.plokhotnyuk.jsoniter_scala.core.readFromString
import munit.FunSuite
import org.scalacheck.{Gen, Prop, Test}

import java.time.Instant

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
            .including(kind, show = true)
        )
      val hashed = summon[Hashed[UiState]]
      hashed.state(Hashed.entries(Hashed.fragment(hashed.entries(state)))) == state &&
      state.filtered(identity).choosing(state.tab).lists == state.lists
    })

  test("unreadable list state is dropped, an item target clears a hiding query"):
    val hashed = summon[Hashed[ListState]]
    assertEquals(hashed.state(Hashed.entries("listItem=bad&listGoal=&listQ=%20&tasksDone=no")), ListState.none)
    assertEquals(ListState.none.searching(ListState.Query.read("hidden")).pointing(QueueItem.Id(2)).query, None)

  test("paging appends without moving a row already shown and is independent of page size"):
    holds(Prop.forAll(Gen.listOf(Gen.alphaStr), Gen.choose(1, 25)) { (values, size) =>
      val rows = values.toVector
      val count = summon[DomValue[UiConfig.Rows]].read(size.toString).toOption.get
      val configured = ListPage.Size.configured(count)
      val first = ListPage.first(rows, configured)
      val next = first.more(configured)
      @scala.annotation.tailrec
      def finished(page: ListPage[String]): ListPage[String] =
        if page.remaining.isEmpty then page else finished(page.more(configured))
      val last = finished(first)
      next.shown.take(first.shown.size) == first.shown && last.shown == rows && last.remaining.isEmpty
    })

  test("goal and worklog routes round trip, including escaped goal slugs"):
    val addressed = summon[Addressed[Route]]
    Vector(
      Route.Activity(Activity.Tab.Worklog),
      Route.GoalPage(Goal.Slug("bronze & iron/🏺")),
      Route.GoalPage(Goal.Slug("%?#"))
    ).foreach { route =>
      assertEquals(addressed.route(Addressed.segments(Addressed.pathname(addressed.path(route)))), Some(route))
      assertEquals(route.tab, Some(Route.Tab.Research))
    }
    assertEquals(addressed.route(Vector("research", "goals", "%zz")), None)

  private def listed(id: Int, topic: Option[String], createdAt: Option[String] = None): Lists.Row =
    Lists.Row(
      QueueItem(
        id = summon[DomValue[QueueItem.Id]].read(id.toString).toOption.get,
        list = QueueImported.List("tasks"),
        text = QueueItem.Text("Read the source"),
        topic = topic.flatMap(summon[DomValue[QueueItem.Topic]].read(_).toOption),
        status = QueueItem.Status("open"),
        reason = None,
        createdAt = createdAt.flatMap(summon[DomValue[QueueItem.At]].read(_).toOption),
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

  test("a list's group heading and summary read as master's"):
    assertEquals(
      Lists.heading(ListState.Kind.Tasks, Some(QueueItem.Topic("**Queue** > proto_indo_european"))),
      ("Proto indo european", Vector("Queue"))
    )
    assertEquals(Lists.heading(ListState.Kind.Tasks, None), ("Uncategorised", Vector.empty))
    assertEquals(Lists.heading(ListState.Kind.Log, None), ("Undated", Vector.empty))
    val rows = Vector(
      listed(1, topic = Some("a")),
      listed(2, topic = Some("a")),
      listed(3, topic = Some("b")),
      listed(3, topic = Some("b"))
    )
    assertEquals(Lists.summary(ListState.Kind.Tasks, rows), "3 open")
    assertEquals(Lists.summary(ListState.Kind.Acquire, rows), "3 to get")
    assertEquals(Lists.summary(ListState.Kind.Log, rows), "3 entries · 2 days")
    holds(Prop.forAll(Gen.listOf(Gen.oneOf("a_b", "**X** > y_z", "", "plain words"))) { topics =>
      topics.forall(topic =>
        val (title, path) =
          Lists.heading(ListState.Kind.Tasks, summon[DomValue[QueueItem.Topic]].read(topic).toOption)
        !title.contains('_') && path.forall(part => !part.contains("**"))
      )
    })

  test("list order is total and stable under input permutations, ties and repeated identifiers"):
    holds(Prop.forAll(Gen.listOf(Gen.option(Gen.oneOf("2026-12-19", "2026-12-20", "Bronze Age")))) { topics =>
      val rows = topics.zipWithIndex.map((topic, id) => listed(id, topic = topic)).toVector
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

  test("a polled or older page merges in: every item once, the newer copy kept, nothing already shown lost"):
    val ids = Gen.listOf(Gen.choose(0, 30)).map(_.distinct.toVector)
    holds(Prop.forAll(ids, ids) { (newerIds, shownIds) =>
      val newer = newerIds.map(id => listed(id, topic = Some("2026-12-20")))
      val shown = shownIds.map(id => listed(id, topic = None))
      val merged = Lists.merged(newer = newer, shown = shown)
      val mergedIds = merged.map(_.item.id)
      mergedIds.distinct == mergedIds &&
      mergedIds.toSet == (newer ++ shown).map(_.item.id).toSet &&
      newer.forall(row => merged.find(_.item.id == row.item.id).contains(row)) &&
      Lists.merged(newer = merged, shown = shown) == merged
    })

  test("list filtering keeps order and gives each remaining topic one heading"):
    val rows = Lists.ordered(
      ListState.Kind.Tasks,
      Vector(listed(1, topic = Some("Bronze")), listed(2, topic = Some("Iron")), listed(3, topic = Some("Bronze")))
    )
    val filtered = Lists.filtered(rows, ListState.none.searching(ListState.Query.read("bronze")))
    assertEquals(filtered.map(_.item.id), Vector(QueueItem.Id(1), QueueItem.Id(3)))
    assertEquals(filtered.map(_.group), Vector(Lists.Group.First, Lists.Group.Following))
    val targeted =
      Lists.filtered(rows, ListState(Set.empty, None, Some(QueueItem.Id(2)), ListState.Query.read("missing")))
    assertEquals(targeted.map(_.item.id), Vector(QueueItem.Id(2)))
    ListState.Kind.values.foreach(kind => assertEquals(ListState.Kind.read(kind.wire), Some(kind)))
    assertEquals(ListState.Kind.read("unknown"), None)

  test("worklog groups use the trimmed topic's first day, then their newest entry, with undated groups last"):
    val rows = Vector(
      listed(3, topic = None),
      listed(2, topic = Some("Earlier"), createdAt = Some("2026-12-19T23:59:59Z")),
      listed(4, topic = Some("2026-12-20")),
      listed(1, topic = Some(" 2026-12-20/21 "))
    )
    assertEquals(
      Lists.ordered(ListState.Kind.Log, rows).map(_.item.id),
      Vector(QueueItem.Id(1), QueueItem.Id(4), QueueItem.Id(2), QueueItem.Id(3))
    )

  test("a requested item forces all rows while ordinary lists keep the done switch"):
    assertEquals(Lists.all(ListState.Kind.Tasks, ListState.none), QueueItem.All(literal = false))
    assertEquals(
      Lists.all(ListState.Kind.Tasks, ListState.none.including(ListState.Kind.Tasks, show = true)),
      QueueItem.All(literal = true)
    )
    assertEquals(
      Lists.all(ListState.Kind.Acquire, ListState.none.pointing(QueueItem.Id(1))),
      QueueItem.All(literal = true)
    )
    assertEquals(Lists.all(ListState.Kind.Log, ListState.none), QueueItem.All(literal = true))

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

  private def step(id: Long, status: String, day: Int): ManagerInfo.Item =
    readFromString[ManagerInfo.Item](
      s"""{"id":$id,"manager":"seed:g","kind":"article-compile","target":"t$id","status":"$status","priority":0,
         |"attempts":1,"failures":0,"run":null,"notBefore":null,"hold":null,"outcome":null,"origin":"plan",
         |"marks":[],"createdAt":"2026-12-01T00:00:00Z","updatedAt":"2026-12-1${day}T00:00:00Z"}""".stripMargin
    )

  test("a goal's plan lists running steps first, then to do, stopped and done, newest first in each"):
    val shown = Research.planSteps(
      Vector(
        step(1, "done", 1),
        step(2, "done", 5),
        step(3, "pending", 2),
        step(4, "active", 3),
        step(5, "failed", 4),
        step(5, "failed", 4)
      )
    )
    assertEquals(shown.map(item => Research.written(item.id)), Vector("4", "3", "5", "2", "1"))
    holds(Prop.forAll(Gen.listOf(Gen.oneOf("done", "active", "pending", "failed", "held"))) { statuses =>
      val ranks = Research
        .planSteps(
          statuses.zipWithIndex.toVector.map((status, index) => step(index.toLong, status, 1))
        )
        .map(item => Research.Mark.of(item).rank)
      ranks == ranks.sorted && ranks.size <= 12
    })
    assertEquals(Research.stepName(step(9, "done", 1)), "Article compile — t9")

  test("goal page words: days apart, ids as words and an empty plan"):
    val now = Instant.parse("2026-12-28T12:00:00Z")
    assertEquals(Research.days(at = now, now = now), "today")
    assertEquals(Research.days(at = Instant.parse("2026-12-27T23:00:00Z"), now = now), "yesterday")
    assertEquals(Research.days(at = Instant.parse("2026-12-22T00:00:00Z"), now = now), "6 days ago")
    assertEquals(Research.days(at = Instant.parse("2026-12-29T00:00:00Z"), now = now), "tomorrow")
    assertEquals(Research.days(at = Instant.parse("2026-12-31T00:00:00Z"), now = now), "in 3 days")
    assertEquals(Research.humanize("comparative-religion"), "Comparative religion")
    assertEquals(Research.emptyPlan(None), "No steps yet: the goal's agents have not planned its work.")
    assertEquals(Research.items(1), "1 item")
    assertEquals(Research.items(3), "3 items")

  test("a goal's links narrow the filter to that goal alone"):
    val trade = Research.toGoal(Goal.Slug("bronze-age-trade"), Filter.none)
    assertEquals(trade.goal, Some(Search.Goal("bronze-age-trade")))
    val moved = Research.toGoal(Goal.Slug("norse-religion"), trade)
    assertEquals(moved.goal, Some(Search.Goal("norse-religion")))
    assertEquals(moved.chipsOf(Filter.Chip.Field.Goals).size, 1)

  test("a re-check asks for one item or for all, and says what it found"):
    val one = Lists.recheck(Some(QueueItem.Id(42)))
    assertEquals(one.id, Some(Worklist.Id(42)))
    assertEquals(one.all, None)
    assertEquals(one.by, Some(Worklist.Label("web")))
    val every = Lists.recheck(None)
    assertEquals(every.all, Some(Rechecked.All(literal = true)))
    assertEquals(every.id, None)
    assertEquals(every.dryRun, None)

  test("linking a source ticks the item off with the ingest tag once"):
    val tag = QueueItem.Reason("ingested as [[smith2020]]")
    val citekey = Citekey("smith2020")
    assertEquals(Lists.fulfilled(None, citekey), Some(tag))
    assertEquals(
      Lists.fulfilled(Some(QueueItem.Reason("needed for ch. 2")), citekey),
      Some(QueueItem.Reason("needed for ch. 2 · ingested as [[smith2020]]"))
    )
    assertEquals(Lists.fulfilled(Some(tag), citekey), Some(tag))
    assertEquals(Lists.fulfilled(Some(QueueItem.Reason("  ")), citekey), Some(tag))

  test("the link picker searches for the item's title, else its author, else its text"):
    assertEquals(
      Lists.searchQuery(QueueItem.Text("Bronze Age trade: a survey")),
      "Bronze Age trade"
    )
    assertEquals(
      Lists.searchQuery(QueueItem.Text("Smith, J. (2020). Bronze Age trade: a survey. Journal of X.")),
      "J. Smith"
    )
    assertEquals(Lists.searchQuery(QueueItem.Text("")), "")
