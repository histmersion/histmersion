package com.histmersion
package api.automation.goals

import api.kernel.Markdown
import api.kernel.creator.Creation
import api.kernel.time.Year
import kernel.Newtype

import io.github.iltotore.iron.constraint.any.Pure
import munit.FunSuite

import java.time.Instant

final class GoalMarkdownSuite extends FunSuite:
  import GoalMarkdownSuite.Moment

  private def at: Goal.At = Goal.At.lift.carried(Moment.of(Instant.parse("2026-12-16T10:41:41Z")))

  private def goal(slug: Goal.Slug, parent: Option[Goal.Slug]): Goal = Goal(
    slug = slug,
    title = Goal.Title("Capture goal"),
    status = Goal.Status("planned"),
    notes = Some(Goal.Notes("A deterministic fixture.")),
    tags = Vector(Goal.Tag("bronze-age")),
    regions = Vector.empty,
    periodStart = Some(Year(-1200L)),
    periodEnd = None,
    parentSlug = parent,
    updatedAt = at,
    creator = Creation(Creation.Kind.Unattributed, Some(Creation.Surface.Rest), None, None, None, None),
    createdAt = at
  )

  test("a goal reads as master's GoalsMarkdown.goal, an open period as from its start"):
    assertEquals(
      goal(Goal.Slug("zzm9_capture"), Some(Goal.Slug("zzm9_parent"))).markdown,
      Markdown.lines(
        Vector(
          "# Capture goal",
          "",
          "_`zzm9_capture` · planned_  ",
          "**Period:** from 1200 BCE  ",
          "**Parent:** `zzm9_parent`  ",
          "**Tags:** bronze-age",
          "",
          "A deterministic fixture.  ",
          "_Updated: 2026-12-16T10:41:41Z_  ",
          "_Created by an unnamed caller via the REST API at 2026-12-16T10:41:41Z_"
        )
      )
    )

  test("a cut list names the next offset, a whole one only its count, an empty one past its end"):
    val two = Vector(goal(Goal.Slug("a"), None), goal(Goal.Slug("b"), None))
    assertEquals(
      Goal.List.markdown(Goal.List(Goal.Count(3), two, Goal.Count(0), Some(Goal.Count(2)))),
      Markdown.lines(
        Vector(
          "### 2 of 3 goal(s)",
          "",
          "- **Capture goal** `a` _(planned)_ (from 1200 BCE)",
          "- **Capture goal** `b` _(planned)_ (from 1200 BCE)",
          "",
          "_showing 1–2 of 3 — next: offset=2 — full set: limit=3_"
        )
      )
    )
    assertEquals(
      Goal.List.markdown(Goal.List(Goal.Count(2), two, Goal.Count(0), None)),
      Markdown.lines(
        Vector(
          "### 2 goal(s)",
          "",
          "- **Capture goal** `a` _(planned)_ (from 1200 BCE)",
          "- **Capture goal** `b` _(planned)_ (from 1200 BCE)"
        )
      )
    )
    assertEquals(
      Goal.List.markdown(Goal.List(Goal.Count(2), Vector.empty, Goal.Count(5), None)),
      Markdown.lines(Vector("_No matching goals._", "\n_offset=5 is past the end: there are 2_"))
    )

  test("a view lists sub-goals, links with what they name, the run cap and the approved plan"):
    val link = Goal.Link(Goal.Link.Kind.QueueItem, Goal.Link.Ref("1"), Some(Goal.Link.Note("first")), None, at, None)
    val query = Goal.Link(Goal.Link.Kind.Query, Goal.Link.Ref("harbour walls"), None, None, at, None)
    val plan = Goal.Plan(
      goal = Goal.Slug("zzm9_capture"),
      rationale = Goal.Plan.Text("Start at the harbour."),
      subGoals = Vector.empty,
      queries = Vector(Goal.Plan.Text("harbour walls")),
      works = Vector.empty,
      dropped = Vector.empty
    )
    val shown = Goal.View
      .markdown(
        Goal.View(
          goal(Goal.Slug("zzm9_capture"), None),
          Vector(goal(Goal.Slug("zzm9_child"), None)),
          Vector(query, link),
          Some(plan),
          None
        )
      )
    assert(shown.toString.contains("## Sub-goals\n\n- `zzm9_child` — Capture goal _(planned)_"), shown.toString)
    assert(
      shown.toString.contains(
        "## Links\n\n- query: \"harbour walls\"\n- queue-item: queue item 1 (missing) · first"
      ),
      shown.toString
    )
    assert(
      shown.toString.endsWith("## Approved plan\n\nStart at the harbour.\n\n- query: harbour walls"),
      shown.toString
    )

object GoalMarkdownSuite:
  type Moment = Moment.T
  object Moment extends Newtype[Instant, Pure]:
    def of(instant: Instant): Moment = carry(instant)
