package com.histmersion
package api.automation.activity

import api.kernel.Markdown
import kernel.Newtype

import io.github.iltotore.iron.constraint.any.Pure
import munit.FunSuite

import java.time.Instant

final class ActivityMarkdownSuite extends FunSuite:
  import ActivityMarkdownSuite.{Moment, Text}

  private def at: ActivityPage.At = ActivityPage.At.lift.carried(Moment.of(Instant.parse("2026-12-23T10:15:30Z")))

  private def run: ActivityPage.Entry = ActivityPage.Entry(
    key = ActivityPage.Entry.Key("run:01900000-0000-7000-8000-000000000001"),
    kind = ActivityPage.Entry.Kind.Run,
    at = at,
    state = Some(ActivityPage.Entry.State("failed")),
    what = Some(ActivityPage.Entry.What("enrich-source")),
    text = None,
    error = Some(ActivityPage.Entry.Text("the model refused")),
    endedAt = Some(at),
    goal = Some(ActivityPage.Goal("rome")),
    job = Some(ActivityPage.Entry.Job("01900000-0000-7000-8000-000000000001")),
    by = None,
    citekey = Some(ActivityPage.Entry.Citekey("smith2020")),
    article = None,
    queueItem = None,
    queueList = None,
    approval = None,
    target = Some(ActivityPage.Entry.Target("smith2020")),
    targetKind = None
  )

  private def note: ActivityPage.Entry = ActivityPage.Entry(
    key = ActivityPage.Entry.Key("log:4"),
    kind = ActivityPage.Entry.Kind.Log,
    at = at,
    state = None,
    what = None,
    text = Some(ActivityPage.Entry.Text("enriched\nsmith2020")),
    error = None,
    endedAt = None,
    goal = None,
    job = None,
    by = Some(ActivityPage.Entry.Writer("agent")),
    citekey = None,
    article = None,
    queueItem = Some(ActivityPage.Entry.QueueItem(4)),
    queueList = Some(ActivityPage.Entry.QueueList("log")),
    approval = None,
    target = None,
    targetKind = None
  )

  private def page(entries: Vector[ActivityPage.Entry], next: Option[ActivityPage.Cursor]): ActivityPage =
    ActivityPage(
      entries = entries,
      next = next,
      counts = ActivityPage.Counts(running = ActivityPage.Count(1), problemsWeek = ActivityPage.Count(2))
    )

  private def rendered(answer: ActivityPage): String =
    Text.of(ActivityOperations.markdown(ActivityOperations.Page, ActivityMarkdownSuite.asked, answer))

  test("a run line names its minute, kind, short id, pipeline and subject, state, error and goal"):
    val text = rendered(page(Vector(run), None))
    assert(
      text.contains(
        "- 2026-12-23 10:15 · **Agent work** `01900000` · enrich-source — smith2020 · failed — the model refused _(goal rome)_"
      ),
      text
    )
    assert(text.startsWith("_running now: 1 · failed in the last 7 days: 2_"), text)

  test("a note is its text on one line; an older page is offered by its cursor"):
    val text = rendered(page(Vector(note), Some(ActivityPage.Cursor("2026-12-23T10:15:30Z~log:4"))))
    assert(text.contains("- 2026-12-23 10:15 · **Note** · enriched smith2020"), text)
    assert(text.contains("_older activity: before=2026-12-23T10:15:30Z~log:4_"), text)

  test("an empty page says so"):
    assert(rendered(page(Vector.empty, None)).contains("_No activity._"))

object ActivityMarkdownSuite:
  def asked: ActivityPage.Asked =
    ActivityPage.Asked(show = None, since = None, goal = None, limit = None, before = None)

  private object Moment extends Newtype[Instant, Pure]:
    def of(instant: Instant): Moment.T = carry(instant)

  private object Text extends Newtype[String, Pure]:
    def of(markdown: Markdown): String = unwrap(lift.carried(markdown))
