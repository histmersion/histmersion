package com.histmersion
package domain.automation.activity

import domain.automation.subjects.Goal
import domain.kernel.entity.Id
import kernel.Newtype

import io.github.iltotore.iron.constraint.any.Pure
import munit.FunSuite

import java.time.Instant
import java.util.UUID

import scala.annotation.tailrec

final class TimelineSuite extends FunSuite:
  import Timeline.*

  private val noon = Instant.parse("2026-12-20T12:00:00Z")

  private def at(seconds: Long): At = At.of(noon.plusSeconds(seconds))

  private def entry(kind: Kind, id: String, seconds: Long, phase: Phase = Phase.Quiet): Entry[String] =
    Entry(Key.read(Kind.prefix(kind) + id), kind, at(seconds), phase, None, None, id)

  private def query(show: Show = Show.Everything, limit: Int = 30, before: Option[Cursor] = None): Query =
    Query(show = show, since = None, goal = None, limit = Limit.lift.carried(Counted.of(limit)), before = before)

  private object Counted extends Newtype[Int, Pure]:
    def of(value: Int): T = carry(value)

  private def all: Vector[Entry[String]] = Vector(
    entry(Kind.Job, "0190a", 0, Phase.Running),
    entry(Kind.Job, "0190b", 0, Phase.Failed),
    entry(Kind.Run, "0190c", 60),
    entry(Kind.Log, "7", 60),
    entry(Kind.Log, "12", 60),
    entry(Kind.Decision, "3", 120)
  )

  test("newest first; on one instant the key decides, descending, so the order is total"):
    val page = query().page(all, Remainder.Exhausted)
    assertEquals(page.entries.map(_.shown), Vector("3", "0190c", "7", "12", "0190b", "0190a"))
    assertEquals(page.next, None)

  test("pages of every size join into the whole list, each cursor read back from its text"):
    val whole = query().page(all, Remainder.Exhausted).entries
    (1 to all.size + 1).foreach { size =>
      @tailrec def walk(before: Option[Cursor], gathered: Vector[Entry[String]]): Vector[Entry[String]] =
        val page = query(limit = size, before = before).page(all, Remainder.Exhausted)
        page.next match
          case None       => gathered ++ page.entries
          case Some(next) =>
            val read = Cursor.Text.of(next).read
            assertEquals(read, Some(Some(next)))
            walk(read.flatten, gathered ++ page.entries)
      assertEquals(walk(None, Vector.empty), whole, s"size $size")
    }

  test("an unread remainder keeps the next cursor on a full page and nowhere else"):
    assertEquals(query(limit = 6).page(all, Remainder.Possible).next.nonEmpty, true)
    assertEquals(query(limit = 7).page(all, Remainder.Possible).next, None)

  test("views keep their kinds and phases; a note keeps its writer's view"):
    val agentNote = Entry(Key.read("log:1"), Kind.Log, at(0), Phase.Quiet, None, Some(Writer.Agent), "agent")
    val jobNote = Entry(Key.read("log:2"), Kind.Log, at(0), Phase.Quiet, None, Some(Writer.Job), "job")
    val notes = all ++ Vector(agentNote, jobNote)
    def shown(show: Show): Set[String] = query(show = show).page(notes, Remainder.Exhausted).entries.map(_.shown).toSet
    assertEquals(shown(Show.Running), Set("0190a"))
    assertEquals(shown(Show.Problems), Set("0190b"))
    assertEquals(shown(Show.Agents), Set("0190c", "agent"))
    assertEquals(shown(Show.Jobs), Set("0190a", "0190b", "job"))
    assertEquals(shown(Show.Yours), Set("3"))

  test("a goal and a since bound narrow the list"):
    val filed = Entry(Key.read("log:9"), Kind.Log, at(30), Phase.Quiet, Some(Goal.Slug("rome")), None, "filed")
    val narrowed =
      Query(
        show = Show.Everything,
        since = Some(at(30)),
        goal = Some(Goal.Slug("rome")),
        limit = Limit(30),
        before = None
      )
    assertEquals(narrowed.page(all :+ filed, Remainder.Exhausted).entries.map(_.shown), Vector("filed"))
    val recent = Query(show = Show.Everything, since = Some(at(60)), goal = None, limit = Limit(30), before = None)
    assertEquals(recent.page(all, Remainder.Exhausted).entries.size, 4)

  test("the views parse from their words, folded and trimmed; a blank word is everything"):
    assertEquals(Show.parsed(Show.Wire(" Agents ")), Some(Show.Agents))
    assertEquals(Show.parsed(Show.Wire("all")), Some(Show.Everything))
    assertEquals(Show.parsed(Show.Wire("")), Some(Show.Everything))
    assertEquals(Show.parsed(Show.Wire("everything")), None)
    Show.values.foreach(show => assertEquals(Show.parsed(show.wire), Some(show)))

  test("since reads an instant, a date or a time ago; a blank bound is none and anything else is refused"):
    val now = at(0)
    assertEquals(
      Since.bound(Since("2026-12-19T08:00:00Z"), now),
      Some(Some(At.of(Instant.parse("2026-12-19T08:00:00Z"))))
    )
    assertEquals(Since.bound(Since("2026-12-19"), now), Some(Some(At.of(Instant.parse("2026-12-19T00:00:00Z")))))
    assertEquals(Since.bound(Since("2h"), now), Some(Some(at(-7200))))
    assertEquals(Since.bound(Since("7D"), now), Some(Some(at(-7 * 86400))))
    assertEquals(Since.bound(Since(" "), now), Some(None))
    assertEquals(Since.bound(Since("soon"), now), None)

  test("a cursor's text round-trips; a blank text is no cursor and a foreign one is refused"):
    val cursor = Cursor(at(5), Key.read("run:01900000-0000-7000-8000-000000000001"))
    assertEquals(Cursor.Text.of(cursor).read, Some(Some(cursor)))
    assertEquals(Cursor.Text("").read, Some(None))
    assertEquals(Cursor.Text("yesterday~run:1").read, None)
    assertEquals(Cursor.Text("2026-12-20T12:00:00Z~elsewhere:1").read, None)

  test("an anchor bounds another kind by the instant alone, its own kind by the id"):
    val text = "01900000-0000-7000-8000-000000000005"
    val id = UUID.fromString(text)
    val ownKind = Cursor(at(0), Key.read("job:" + text))
    assertEquals(ownKind.anchor[String](Kind.Job), Some(Anchor(at(0), Id.of[String](id))))
    val laterKind = Cursor(at(0), Key.read("log:4"))
    assertEquals(laterKind.anchor[String](Kind.Job), Some(Anchor(at(0), Id.of[String](UUID(-1L, -1L)))))
    val earlierKind = Cursor(at(0), Key.read("decision:4"))
    assertEquals(earlierKind.anchor[String](Kind.Job), Some(Anchor(at(0), Id.of[String](UUID(0L, 0L)))))
    assertEquals(Cursor(at(0), Key.read("job:broken")).anchor[String](Kind.Job), None)

  test("limits clamp to one through the most, the standard when none is asked"):
    val limits = Limits(standard = Limit(30), most = Limit(500))
    assertEquals(limits.clamped(None), Limit(30))
    assertEquals(limits.clamped(Some(Limit(0))), Limit(1))
    assertEquals(limits.clamped(Some(Limit(900))), Limit(500))

  test("the counts take running runs and jobs and those failed since the week's start"):
    val old = entry(Kind.Run, "old", -8 * 86400, Phase.Failed)
    assertEquals(
      Counts.of(all :+ old, weekAgo = at(-7 * 86400)),
      Counts(running = Count.of(1), problemsWeek = Count.of(1))
    )
    assertEquals(Counts.of(all, at(0)).adding(Count.of(2)).running, Count.of(3))
