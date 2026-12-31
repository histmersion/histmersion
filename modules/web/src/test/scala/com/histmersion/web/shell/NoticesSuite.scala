package com.histmersion
package web.shell

import api.kernel.operation.Permission
import api.personal.Seen
import api.samples.personal.PersonalSamples
import web.activity.Activity.Tab as ActivityTab
import web.automation.AutomationFixtures.{mounted, Recording}
import web.kernel.entitlement.Entitlements
import web.windows.WindowKey

import com.github.plokhotnyuk.jsoniter_scala.core.writeToString
import com.raquo.laminar.api.L.*
import munit.FunSuite

import scala.math.Ordering.Implicits.infixOrderingOps

final class NoticesSuite extends FunSuite:
  private val earlier = PersonalSamples.earlier
  private val later = PersonalSamples.later

  private def counter(board: Seen.Board, latest: Seen.At, seen: Option[Seen.At], count: Option[Seen.Count]) =
    val fresh = if seen.forall(latest > _) then Seen.Fresh(literal = true) else Seen.Fresh(literal = false)
    Seen.Counter(board, count, latest = Some(latest), seen = seen, fresh)

  private val counters = Notices.indexed(PersonalSamples.counters)

  private val reader = Entitlements.of(Vector(Permission.Name("personal.read")))
  private val writer = Entitlements.of(Vector(Permission.Name("personal.read"), Permission.Name("personal.write")))

  test("each watched window and list page is its own board; the others watch none"):
    assertEquals(Notices.boardOf(WindowKey.Goals), Some(Notices.goals))
    assertEquals(Notices.boardOf(WindowKey.Tasks), Some(Notices.tasks))
    assertEquals(Notices.boardOf(WindowKey.Approvals), Some(Notices.approvals))
    assertEquals(Notices.boardOf(WindowKey.Acquire), Some(Notices.acquire))
    assertEquals(Notices.boardOf(WindowKey.Log), Some(Notices.log))
    assertEquals(Notices.boardOf(WindowKey.Jobs), None)
    assertEquals(Notices.boardOf(Route.Research(ResearchSection.Decisions)), Some(Notices.approvals))
    assertEquals(Notices.boardOf(Route.Research(ResearchSection.Backlog)), Some(Notices.tasks))
    assertEquals(Notices.boardOf(Route.Activity(ActivityTab.Worklog)), Some(Notices.log))
    assertEquals(Notices.boardOf(Route.Activity(ActivityTab.Jobs)), None)
    assertEquals(Notices.boardOf(Route.Research(ResearchSection.Overview)), None)

  test("every board has a side link that shows it, and a page or window that marks it"):
    val links = Route.Tab.Research.sections.flatMap(Notices.shownOn)
    assertEquals(links.toSet, Set(Notices.goals, Notices.tasks, Notices.approvals, Notices.acquire, Notices.log))
    assertEquals(links.distinct, links)
    assertEquals(Notices.shownOn(Route.Research(ResearchSection.Models)), None)

  test("an open window or the current page with news is marked read at the latest change it showed"):
    val watching = Notices.Watched(Vector(WindowKey.Tasks, WindowKey.Jobs), Route.Research(ResearchSection.Overview))
    assertEquals(Notices.toMark(watching, counters), Vector(Notices.tasks -> later))
    val onPage = Notices.Watched(Vector.empty, Route.Research(ResearchSection.Goals))
    assertEquals(Notices.toMark(onPage, counters), Vector(Notices.goals -> later))
    val seenAlready = Notices.Watched(Vector(WindowKey.Approvals, WindowKey.Acquire), Route.Explore)
    assertEquals(Notices.toMark(seenAlready, counters), Vector.empty, "nothing new: nothing to send")
    val closed = Notices.Watched(Vector.empty, Route.Explore)
    assertEquals(Notices.toMark(closed, counters), Vector.empty, "a closed board stays marked new")
    val twice = Notices.Watched(Vector(WindowKey.Tasks), Route.Research(ResearchSection.Backlog))
    assertEquals(Notices.toMark(twice, counters), Vector(Notices.tasks -> later))

  test("once marked, a board is not new, and an older mark never moves it back"):
    val marked = Notices.seenAt(counter(Notices.tasks, later, Some(earlier), None), later)
    assertEquals(marked.seen, Some(later))
    assert(!Notices.fresh(marked))
    val kept = Notices.seenAt(counter(Notices.tasks, later, Some(later), None), earlier)
    assertEquals(kept.seen, Some(later))
    assert(!Notices.fresh(kept))
    assert(Notices.fresh(Notices.seenAt(counter(Notices.tasks, later, None, None), earlier)))

  test("the count hides none and caps many at 99+"):
    assertEquals(Notices.badge(Seen.Count(0)), None)
    assertEquals(Notices.badge(Seen.Count(7)), Some("7"))
    assertEquals(Notices.badge(Seen.Count(99)), Some("99"))
    assertEquals(Notices.badge(Seen.Count(460)), Some("99+"))

  test("what a screen reader hears beside the label"):
    assertEquals(Notices.spoken(None), "")
    assertEquals(Notices.spoken(Some(counter(Notices.tasks, earlier, Some(earlier), Some(Seen.Count(0))))), "")
    assertEquals(
      Notices.spoken(Some(counter(Notices.tasks, later, Some(earlier), Some(Seen.Count(12))))),
      "12 open, something new"
    )
    assertEquals(Notices.spoken(Some(counter(Notices.goals, later, Some(earlier), None))), "something new")

  test("the side links show the counts and news, and opening a board marks it read once"):
    val marked = Seen.Counters(
      PersonalSamples.counters.boards.map(each =>
        if each.key == Notices.tasks then Notices.seenAt(each, later) else each
      )
    )
    val transport = Recording(call =>
      if call.segments.contains("seen") then (200, writeToString(marked))
      else (200, writeToString(PersonalSamples.counters))
    )
    val watched = Var(Notices.Watched(Vector.empty, Route.Explore))
    val notices = Notices(transport, watched.signal)
    def link(route: Route) = a(span(route.label), notices.badge(route))
    mounted(
      div(
        notices.tracking(writer, EventStream.empty),
        link(Route.Research(ResearchSection.Backlog)),
        link(Route.Research(ResearchSection.Decisions)),
        link(Route.Research(ResearchSection.Acquire)),
        link(Route.Research(ResearchSection.Overview))
      )
    ) { container =>
      val links = container.querySelectorAll("a")
      assert(links(0).classList.contains("has-news"))
      assertEquals(links(0).querySelector(".side-count").textContent, "12")
      assertEquals(links(0).querySelector(".sr-only").textContent, ", 12 open, something new")
      assert(!links(1).classList.contains("has-news"))
      assert(links(1).querySelector(".side-count").classList.contains("side-count--attn"))
      assert(!links(0).querySelector(".side-count").classList.contains("side-count--attn"))
      assertEquals(links(2).querySelector(".side-count").textContent, "99+")
      assertEquals(links(3).querySelectorAll(".side-count").length, 0)
      assertEquals(transport.calls.now().map(_.path), Vector("/api/ui/counters"))
      watched.set(Notices.Watched(Vector(WindowKey.Tasks), Route.Explore))
      assert(!links(0).classList.contains("has-news"))
      val marks = transport.calls.now().drop(1)
      assertEquals(marks.map(_.path), Vector("/api/ui/seen/tasks"))
      assertEquals(marks.flatMap(_.body), Vector("""{"at":"2026-12-20T12:00:00Z"}"""))
      watched.set(Notices.Watched(Vector(WindowKey.Tasks, WindowKey.Jobs), Route.Explore))
      assertEquals(transport.calls.now().size, 2, "a board marked once is not marked again")
    }

  test("a reader sees the badges but marks nothing, and without the grant the page asks nothing"):
    val transport = Recording(_ => (200, writeToString(PersonalSamples.counters)))
    val watched = Var(Notices.Watched(Vector(WindowKey.Tasks), Route.Explore))
    val notices = Notices(transport, watched.signal)
    mounted(
      div(notices.tracking(reader, EventStream.empty), a(notices.badge(Route.Research(ResearchSection.Backlog))))
    ) { container =>
      assert(container.querySelector("a").classList.contains("has-news"))
      assertEquals(transport.calls.now().map(_.path), Vector("/api/ui/counters"))
    }
    val none = Recording(_ => (200, writeToString(PersonalSamples.counters)))
    mounted(div(Notices(none, watched.signal).tracking(Entitlements.none, EventStream.empty))) { _ =>
      assertEquals(none.calls.now(), Vector.empty)
    }
