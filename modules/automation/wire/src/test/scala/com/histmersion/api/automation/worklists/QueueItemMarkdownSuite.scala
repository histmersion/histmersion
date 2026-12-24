package com.histmersion
package api.automation.worklists

import api.kernel.Markdown

import munit.FunSuite

final class QueueItemMarkdownSuite extends FunSuite:
  private def item(
      id: QueueItem.Id,
      text: QueueItem.Text,
      topic: Option[QueueItem.Topic],
      status: QueueItem.Status
  ): QueueItem =
    QueueItem(
      id = id,
      list = QueueImported.List("tasks"),
      text = text,
      topic = topic,
      status = status,
      reason = None,
      createdAt = None,
      doneAt = None,
      goal = None,
      createdBy = None,
      closedBy = None,
      creator = None,
      actor = None
    )

  test("a list groups its items by topic in the order of their first item, without its prose blocks"):
    val listing = QueueItem.Listing(
      list = QueueImported.List("tasks"),
      items = Vector(
        item(QueueItem.Id(3), QueueItem.Text("Third"), None, QueueItem.Status("open")),
        item(
          QueueItem.Id(1),
          QueueItem.Text("First"),
          Some(QueueItem.Topic("**Walls** > towers")),
          QueueItem.Status("done")
        ),
        item(QueueItem.Id(2), QueueItem.Text("prose"), None, QueueItem.Status("note"))
      ),
      checks = Vector.empty,
      goals = Vector.empty,
      older = None
    )
    assertEquals(
      QueueItem.Listing.markdown(listing),
      Markdown.lines(
        Vector(
          "### tasks (2 item(s))",
          "",
          "**Walls > towers**",
          "- [x] First  `#1`",
          "",
          "**(no topic)**",
          "- [ ] Third  `#3`"
        )
      )
    )
    assertEquals(
      QueueItem.Listing.markdown(
        QueueItem.Listing(
          QueueImported.List("tasks"),
          items = Vector.empty,
          checks = Vector.empty,
          goals = Vector.empty,
          older = None
        )
      ),
      Markdown.lines(Vector("_tasks: nothing queued._"))
    )

  test("an addition, a change and a removal each answer one line"):
    val done =
      item(QueueItem.Id(4), QueueItem.Text("Measure"), Some(QueueItem.Topic("walls")), QueueItem.Status("done"))
    assertEquals(QueueItem.added(done), Markdown.lines(Vector("added **#4** to tasks · walls: Measure")))
    assertEquals(QueueItem.changed(done), Markdown.lines(Vector("done **#4**: Measure")))
    assertEquals(QueueItem.removed(done), Markdown.lines(Vector("removed **#4**: Measure")))
