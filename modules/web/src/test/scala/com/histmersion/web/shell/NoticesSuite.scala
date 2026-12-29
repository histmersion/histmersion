package com.histmersion
package web.shell

import api.personal.Seen
import kernel.boundary.dom.DomValue

import munit.FunSuite

final class NoticesSuite extends FunSuite:
  private val latest = summon[DomValue[Seen.At]].read("2026-12-29T01:55:25Z").toOption.get

  private def counter(board: Seen.Board, count: Option[Seen.Count], fresh: Boolean): Seen.Counter =
    Seen.Counter(
      board,
      count,
      latest = Some(latest),
      seen = None,
      if fresh then Seen.Fresh(literal = true) else Seen.Fresh(literal = false)
    )

  test("Backlog and To acquire watch their boards; other pages watch none"):
    assertEquals(Notices.board(Route.Research(ResearchSection.Backlog)), Some(Seen.Board("tasks")))
    assertEquals(Notices.board(Route.Research(ResearchSection.Acquire)), Some(Seen.Board("acquire")))
    assertEquals(Notices.board(Route.Research(ResearchSection.Goals)), None)
    assertEquals(Notices.board(Route.Explore), None)

  test("the count shows from one, and above 99 as 99+"):
    assertEquals(Notices.badge(None), None)
    assertEquals(Notices.badge(Some(Seen.Count(0))), None)
    assertEquals(Notices.badge(Some(Seen.Count(116))), Some("99+"))
    assertEquals(Notices.badge(Some(Seen.Count(7))), Some("7"))

  test("a screen reader hears the count and whether something is new"):
    val tasks = counter(Seen.Board("tasks"), Some(Seen.Count(7)), fresh = true)
    assertEquals(Notices.spoken(Some(tasks)), "7 open, something new")
    assertEquals(Notices.spoken(None), "")

  test("opening a watched list marks its newest change seen, once it is fresh"):
    val tasks = counter(Seen.Board("tasks"), Some(Seen.Count(7)), fresh = true)
    val boards = Map(Seen.Board("tasks") -> tasks)
    assertEquals(
      Notices.toMark(Route.Research(ResearchSection.Backlog), boards),
      Some((Seen.Board("tasks"), Seen.Mark(Some(latest))))
    )
    assertEquals(Notices.toMark(Route.Research(ResearchSection.Acquire), boards), None)
    val seen = Map(Seen.Board("tasks") -> counter(Seen.Board("tasks"), Some(Seen.Count(7)), fresh = false))
    assertEquals(Notices.toMark(Route.Research(ResearchSection.Backlog), seen), None)
