package com.histmersion
package domain.automation.worklists

import domain.kernel.creator.Creator
import domain.kernel.entity.Id
import domain.kernel.paging.Paging
import domain.kernel.problem.Problems
import util.data.exchange.{Bundle, Carried}
import util.database.SharedMemory
import util.identity.{Ids, Origin}

import munit.FunSuite

import java.time.{Clock, Instant, LocalDate, ZoneOffset}
import java.util.Random

final class QueueLogPagesSuite extends FunSuite:
  private given Creator = Creator.Unattributed(Creator.Surface.Rest)

  private def clock: Clock = Clock.fixed(Instant.parse("2026-12-23T10:00:00Z"), ZoneOffset.UTC)

  private def queues: QueueService =
    QueueService.InMemory(
      SharedMemory().cell(Vector.empty),
      Carried.Site(
        clock,
        Ids(clock, Random(5)),
        Id.v7[Origin](Instant.parse("2026-12-05T10:00:00Z"), Id.Random(high = 1L, low = 2L))
      )
    )

  private def written[A](found: Either[Problems, A]): A = found.fold(problems => fail(problems.toString), identity)

  private def addition(list: QueueItem.List, text: QueueItem.Text, day: Option[String]): QueueItem.Addition =
    QueueItem.Addition(
      list = list,
      text = text,
      topic = None,
      status = QueueItem.Status.Open,
      reason = None,
      createdAt = day.map(found => Bundle.Time.startOf(LocalDate.parse(found))),
      goal = None,
      job = None
    )

  test("a log page holds the newest entries by creation then id, read oldest first, its oldest the next cursor"):
    val held = queues
    def logged(text: QueueItem.Text, day: String): QueueItem =
      written(held.addition(addition(QueueItem.List.Log, text, Some(day))))
    val one = logged(QueueItem.Text("one"), "2026-12-03")
    val two = logged(QueueItem.Text("two"), "2026-12-01")
    val three = logged(QueueItem.Text("three"), "2026-12-02")
    val _ = written(held.addition(addition(QueueItem.List.Tasks, QueueItem.Text("a task"), None)))
    val four = logged(QueueItem.Text("four"), "2026-12-02")
    val first = written(held.logged(QueueItem.Page(QueueItem.Breadth.Open, Paging.Size(2), None)))
    assertEquals(first.items.map(_.id), Vector(four.id, one.id))
    assertEquals(first.older, Some(four.id))
    val second = written(held.logged(QueueItem.Page(QueueItem.Breadth.Open, Paging.Size(2), first.older)))
    assertEquals(second.items.map(_.id), Vector(two.id, three.id))
    assertEquals(second.older, None)
    assertEquals(
      written(held.logged(QueueItem.Page(QueueItem.Breadth.All, Paging.Size(9), None))).items.map(_.id),
      Vector(two.id, three.id, four.id, one.id)
    )
    assertEquals(
      written(held.logged(QueueItem.Page(QueueItem.Breadth.Open, Paging.Size(2), Some(QueueItem.Id(999))))),
      QueueItem.Paged(Vector.empty, None)
    )

  test("a page cut exactly at the end names no older entry"):
    val held = queues
    val only = written(held.addition(addition(QueueItem.List.Log, QueueItem.Text("only"), Some("2026-12-01"))))
    val page = written(held.logged(QueueItem.Page(QueueItem.Breadth.Open, Paging.Size(1), None)))
    assertEquals(page, QueueItem.Paged(Vector(only), None))
    assertEquals(
      written(held.logged(QueueItem.Page(QueueItem.Breadth.Open, Paging.Size(1), Some(only.id)))),
      QueueItem.Paged(Vector.empty, None)
    )
    val done = written(
      held.patched(
        only.id,
        QueueItem.Patch(
          status = Some(QueueItem.Status.Done),
          text = None,
          topic = None,
          reason = None,
          goal = None,
          closedJob = None,
          actor = None
        )
      )
    )
    assertEquals(written(held.logged(QueueItem.Page(QueueItem.Breadth.Open, Paging.Size(1), None))).items, Vector.empty)
    assertEquals(
      written(held.logged(QueueItem.Page(QueueItem.Breadth.All, Paging.Size(1), None))).items.map(_.id),
      Vector(done.id)
    )
