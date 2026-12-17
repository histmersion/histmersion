package com.histmersion
package domain.automation.worklists

import kernel.Newtype
import util.data.exchange.Bundle

import io.github.iltotore.iron.constraint.any.Pure
import munit.FunSuite

import java.time.LocalDate

final class QueueFileSuite extends FunSuite:
  private object Fixture extends Newtype[String, Pure]:
    def text(raw: String): QueueFile.Text = QueueFile.Text.lift.carried(carry(raw))
    def file(text: QueueFile.Text): String = unwrap(lift.carried(text))
    def item(text: QueueItem.Text): String = unwrap(lift.carried(text))
    def topic(topic: QueueItem.Topic): String = unwrap(lift.carried(topic))

  private def fixture(name: String): String =
    String(getClass.getClassLoader.getResourceAsStream(s"meta/$name").readAllBytes(), "UTF-8")

  private def rendered(file: QueueFile): String = Fixture.file(file.text)

  private def roundTrip(list: QueueItem.List, text: String): String =
    rendered(QueueFile.parsed(list, Fixture.text(text)))

  private def file(list: QueueItem.List): String = list match
    case QueueItem.List.Acquire => "ACQUIRE.md"
    case QueueItem.List.Tasks   => "TASKS.md"
    case QueueItem.List.Log     => "LOG.md"

  private def entries(list: QueueItem.List): Vector[QueueFile.Entry] =
    QueueFile.parsed(list, Fixture.text(fixture(file(list)))).entries

  test("master's ACQUIRE.md and LOG.md render back byte for byte"):
    Vector(QueueItem.List.Acquire, QueueItem.List.Log).foreach { list =>
      val original = fixture(file(list))
      assertEquals(roundTrip(list, original), original)
    }

  test("master's TASKS.md renders back with the one blank line its renderer adds before a bold group"):
    val original = fixture("TASKS.md")
    val out = roundTrip(QueueItem.List.Tasks, original)
    assertEquals(
      out.linesIterator.filter(_.trim.nonEmpty).toList,
      original.linesIterator.filter(_.trim.nonEmpty).toList
    )
    assertEquals(out.count(_ == '\n') - original.count(_ == '\n'), 1)

  test("a rendered file is a fixpoint of parse and render"):
    QueueItem.List.values.foreach { list =>
      val once = roundTrip(list, fixture(file(list)))
      assertEquals(roundTrip(list, once), once, file(list))
    }

  test("ACQUIRE's outstanding lines are open, its completed ones done, and its preamble a note without a topic"):
    val rows = entries(QueueItem.List.Acquire)
    assert(rows.exists(row => row.status == QueueItem.Status.Open && Fixture.item(row.text).contains("Cynthia Eller")))
    assert(
      rows.exists(row =>
        row.status == QueueItem.Status.Done && Fixture.item(row.text).contains("24 foundational books")
      )
    )
    assert(
      rows.exists(row =>
        row.status == QueueItem.Status.Note && row.topic.isEmpty && Fixture.item(row.text).startsWith("# 📥 ACQUIRE")
      )
    )
    val eller = rows.filter(row => Fixture.item(row.text).contains("Cynthia Eller")).flatMap(_.topic).map(Fixture.topic)
    assert(eller.nonEmpty && eller.forall(_.endsWith(" > **Highest value — get first**")), eller.toString)

  test("a LOG bullet takes its entry's date, its indented continuation and its heading as the topic"):
    val rows = entries(QueueItem.List.Log)
    val bullets = rows.filterNot(_.status == QueueItem.Status.Note)
    assert(bullets.nonEmpty)
    assert(bullets.forall(_.createdAt.isDefined))
    assert(rows.exists(_.createdAt.contains(Bundle.Time.startOf(LocalDate.of(2026, 6, 24)))))
    assert(
      rows.exists(_.topic.contains(QueueItem.Topic("2026-06-24/25 — Frontier passes + reviews-first strategy")))
    )
    assert(
      rows.exists(row =>
        Fixture.item(row.text).startsWith("Merged the scattered working files") &&
          Fixture.item(row.text).contains("\n  acquisition queue)")
      )
    )

  test("an empty list renders its preamble, which reads back as notes only"):
    QueueItem.List.values.foreach { list =>
      val out = rendered(QueueFile(list, Vector.empty))
      assert(out.startsWith("# "), out)
      assert(QueueFile.parsed(list, Fixture.text(out)).entries.forall(_.status == QueueItem.Status.Note))
    }

  test("checkbox lists render [ ] and [x], the log plain bullets"):
    def one(list: QueueItem.List, status: QueueItem.Status): String =
      rendered(
        QueueFile(
          list,
          Vector(QueueFile.Entry(QueueItem.Text("a thing"), Some(QueueItem.Topic("Topic")), status, None))
        )
      )
    assert(one(QueueItem.List.Tasks, QueueItem.Status.Open).contains("\n## Topic\n- [ ] a thing\n"))
    assert(one(QueueItem.List.Acquire, QueueItem.Status.Done).contains("\n## Topic\n- [x] a thing\n"))
    assert(one(QueueItem.List.Log, QueueItem.Status.Open).contains("\n## Topic\n- a thing\n"))

  test("the log puts its newest entry first"):
    def dated(text: QueueItem.Text, topic: QueueItem.Topic, day: LocalDate): QueueFile.Entry =
      QueueFile.Entry(text, Some(topic), QueueItem.Status.Open, Some(Bundle.Time.startOf(day)))
    val older = dated(QueueItem.Text("old"), QueueItem.Topic("2026-01-01"), LocalDate.of(2026, 1, 1))
    val newer = dated(QueueItem.Text("new"), QueueItem.Topic("2026-02-01"), LocalDate.of(2026, 2, 1))
    val out = rendered(QueueFile(QueueItem.List.Log, Vector(older, newer)))
    assert(out.indexOf("- new") < out.indexOf("- old"), out)

  test("an import counts its items, its notes and the rows it replaced"):
    val parsed = QueueFile.parsed(QueueItem.List.Tasks, QueueFile.Text("prose\n\n## T\n- [ ] one\n- [x] two\n"))
    assertEquals(
      parsed.imported(Vector(QueueItem.Id(4), QueueItem.Id(9))),
      QueueFile.Imported(QueueFile.Count(2), QueueFile.Count(1), QueueFile.Count(2))
    )
