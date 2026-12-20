package com.histmersion
package web.activity

import api.automation.worklists.{QueueImported, QueueItem}
import api.catalogue.events.Event
import api.catalogue.places.Place
import api.jobs.JobInfo
import api.log.{LogEvent, LogPage}
import kernel.boundary.dom.DomValue
import kernel.boundary.json.NewtypeJson.given
import web.activity.Activity.Tab as ActivityTab
import web.explore.results.Paged
import web.kernel.route.{Addressed, Hashed}
import web.shell.Route
import web.windows.{UiState, WindowKey}

import com.github.plokhotnyuk.jsoniter_scala.core.readFromString
import munit.FunSuite
import org.scalacheck.{Gen, Prop, Test}

final class ActivityLawSuite extends FunSuite:
  private def read[T](text: String)(using dom: DomValue[T]): T = dom.read(text).toOption.get

  private def holds(property: Prop): Unit =
    val result = Test.check(Test.Parameters.default.withMinSuccessfulTests(300), property)
    assert(result.passed, result.status.toString)

  private val text = Gen.oneOf("pleiades:658512", "a b&c=+%/#?", "Ḫattuša", "𐎀𐎁𐎂", "日誌", "line\nbreak")

  private val selection = for
    trace <- Gen.option(text)
    job <- Gen.option(text)
    source <- Gen.option(text)
    problem <- Gen.option(text)
  yield LogSelection(
    trace.map(read[LogEvent.Trace]),
    job.map(read[LogEvent.Key]),
    source.map(read[LogEvent.Key]),
    problem.map(read[LogEvent.ProblemId])
  )

  test("log filters round-trip in the shared hash without changing the open windows or Explore"):
    val hashed = summon[Hashed[UiState]]
    holds(Prop.forAll(selection) { chosen =>
      val state = UiState.none.showing(Vector(WindowKey.Log, WindowKey.About)).logging(chosen)
      hashed.state(Hashed.entries(Hashed.fragment(hashed.entries(state)))) == state
    })

  test("writing the log selection is deterministic and rewriting the hash is idempotent"):
    val hashed = summon[Hashed[LogSelection]]
    holds(Prop.forAll(selection) { chosen =>
      val entries = hashed.entries(chosen)
      hashed.entries(hashed.state(entries)) == entries && hashed.entries(chosen) == entries
    })
    assertEquals(
      hashed.state(Hashed.entries("logJob=old&logJob=new&logTrace=&unrelated=x")).job,
      Some(LogEvent.Key("new"))
    )

  test("item routes round-trip Unicode and reserved characters through a single encoded path segment"):
    val addressed = summon[Addressed[Route]]
    holds(Prop.forAll(text) { text =>
      val routes = Vector(
        Route.PlacePage(read[Place.Id](text)),
        Route.EventPage(read[Event.Id](text)),
        Route.JobPage(read[JobInfo.Id](text))
      )
      routes.forall { route =>
        val path = Addressed.pathname(addressed.path(route))
        addressed.route(Addressed.segments(path)).contains(route)
      }
    })
    assertEquals(addressed.route(Vector("job", "%broken")), None)

  private def item(id: Int, topic: Option[QueueItem.Topic]): QueueItem = QueueItem(
    read[QueueItem.Id](id.toString),
    QueueImported.List("log"),
    QueueItem.Text("entry"),
    topic,
    QueueItem.Status("open"),
    None,
    None,
    None,
    None,
    None,
    None,
    None,
    None
  )

  test("worklog groups are independent of input order, totally ordered by day then id, and lose no entries"):
    val topics = Gen.option(Gen.oneOf(QueueItem.Topic("2026-12-19"), QueueItem.Topic("2026-12-20")))
    holds(Prop.forAll(Gen.listOf(topics)) { topics =>
      val items = topics.zipWithIndex.map((topic, id) => item(id, topic)).toVector
      val groups = Worklog.groups(items)
      val rows = groups.flatMap(_._2)
      groups == Worklog.groups(items.reverse) && rows.size == items.size &&
      rows.map(_.id).distinct.size == items.size &&
      groups.map(_._1) == groups.map(_._1).sorted.reverse && groups.forall((_, rows) => rows == rows.sortBy(_.id))
    })

  private given Paged.Keyed[LogEvent, LogEvent.Id] = _.id

  test("log paging composes in either server order, keeps ties and overlaps once, and preserves total ranks"):
    holds(Prop.forAll(Gen.choose(1, 60), Gen.choose(1, 12)) { (count, size) =>
      val rows = Vector.tabulate(count)(index =>
        LogEvent(
          read[LogEvent.Id](index.toString),
          LogEvent.At("2026-12-20T12:00:00Z"),
          LogEvent.Trace("trace"),
          None,
          LogEvent.Actor.Server,
          Vector.empty,
          LogEvent.What.ToolCalled(LogEvent.Tool("tool"))
        )
      )
      Vector(rows, rows.reverse).forall { ordered =>
        val page = ordered.grouped(size).foldLeft(Paged.empty[LogEvent, LogPage.Cursor]) { (held, rows) =>
          held.appended(rows ++ rows, None)
        }
        val ranks = page.ranked.map(_._1)
        page.rows == ordered && ranks.distinct.size == count && ranks == ranks.sorted && page.next.isEmpty
      }
    })

  test("log requests keep the filters, cursor and configured size together"):
    val selected = LogSelection(
      Some(LogEvent.Trace("trace")),
      Some(LogEvent.Key("job")),
      Some(LogEvent.Key("source")),
      Some(LogEvent.ProblemId("problem"))
    )
    val asked = selected.asked(ActivityTab.Problems, ActivitySuite.config, Some(LogPage.Cursor("older")))
    assertEquals(
      (asked.trace, asked.job, asked.source, asked.problem),
      (selected.trace, selected.job, selected.source, selected.problem)
    )
    assertEquals(asked.before, Some(LogPage.Cursor("older")))
    assertEquals(asked.limit, Some(LogPage.Limit(7)))
    assertEquals(asked.kind, Some(LogPage.Kind("ProblemRaised")))
    assertEquals(selected.asked(ActivityTab.Everything, ActivitySuite.config, None).kind, None)

  test("worklog dates use the leading day of a range, then the newest entry's UTC day; tied groups keep file order"):
    val old = item(1, Some(QueueItem.Topic("a")))
      .copy(createdAt = Some(readFromString[QueueItem.At]("\"2026-12-19T23:59:00Z\"")))
    val fresh = item(2, Some(QueueItem.Topic("a")))
      .copy(createdAt = Some(readFromString[QueueItem.At]("\"2026-12-20T01:00:00Z\"")))
    assertEquals(Worklog.Day.of(old.topic, Vector(old, fresh)), Worklog.Day("2026-12-20"))
    assertEquals(Worklog.Day.of(Some(QueueItem.Topic("2026-12-18/19")), Vector(fresh)), Worklog.Day("2026-12-18"))
    assertEquals(Worklog.Day.of(None, Vector.empty), Worklog.Day(""))
    val tied = item(3, Some(QueueItem.Topic("b"))).copy(createdAt = fresh.createdAt)
    assertEquals(Worklog.groups(Vector(tied, fresh, old)).map(_._1), Vector(old.topic, tied.topic))

  test("structured event descriptions retain the facts of each event kind"):
    val events = Vector(
      LogEvent.What.RequestAnswered(
        LogEvent.Operation("search"),
        LogEvent.Method("GET"),
        LogEvent.Status(200),
        LogEvent.Millis(12L),
        None,
        Some(LogEvent.Search("bronze"))
      ),
      LogEvent.What.RequestsCounted(LogEvent.Operation("search"), LogEvent.Count(10L), LogEvent.Count(2L)),
      LogEvent.What
        .ProviderCalled(LogEvent.Upstream("catalogue"), LogEvent.Host("example.test"), None, LogEvent.Millis(15L)),
      LogEvent.What.Written(
        LogEvent.Table("sources"),
        LogEvent.Change.Insert,
        Some(LogEvent.Count(1L)),
        Vector(LogEvent.Key("book"))
      ),
      LogEvent.What.ProblemRaised(None, LogEvent.ProblemCase("Unreachable")),
      LogEvent.What.Lost(LogEvent.Count(3L), LogEvent.Loss.QueueFull),
      LogEvent.What.ToolCalled(LogEvent.Tool("lookup")),
      LogEvent.What.WritesCounted(LogEvent.Table("sources"), LogEvent.Change.Update, LogEvent.Count(5L))
    )
    val expected =
      Vector("bronze", "2 failed", "unreachable", "book", "Unreachable", "3 log events", "lookup", "5 update")
    events
      .zip(expected)
      .foreach((event, expected) => assert(Activity.description(event).contains(expected), Activity.description(event)))
