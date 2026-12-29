package com.histmersion
package api.library.acquisition

import api.kernel.contribution.PluginStanding as Standing
import api.kernel.problem.Problem
import kernel.Newtype
import kernel.boundary.text.Show.shown
import util.nonempty.NonEmptyVector

import com.github.plokhotnyuk.jsoniter_scala.core.{readFromString, writeToString}
import io.github.iltotore.iron.constraint.any.Pure
import munit.FunSuite

import java.time.Instant

final class AcquisitionMarkdownSuite extends FunSuite:
  private object Moment extends Newtype[Instant, Pure]:
    def at(text: String): T = carry(Instant.parse(text))

  private def item(
      id: Worklist.Id,
      text: Worklist.Text,
      topic: Option[Worklist.Topic],
      status: Worklist.Status
  ): Worklist =
    Worklist(
      id = id,
      list = Worklist.Name("acquire"),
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

  test("marking and queue operations render through their single catalogue"):
    assertEquals(
      AcquisitionOperations
        .markdown(
          AcquisitionOperations.Mark,
          Candidate.Mark(Vector(Candidate.Id(1L)), Candidate.State("seen")),
          Candidate.Marked(Candidate.State("seen"), Candidate.Count(1))
        )
        .shown,
      "1 candidate(s) marked seen."
    )
    val added = item(Worklist.Id(3), Worklist.Text("Get a synthetic atlas"), None, Worklist.Status("open"))
    assert(
      AcquisitionOperations
        .markdown(AcquisitionOperations.Add, Worklist.New(added.text, None, None, None, None, None, None), added)
        .shown
        .contains("#3")
    )

  test("wire records preserve null optionals and present empty collections"):
    val page = Candidate.Listed(None, Candidate.State("new"), Vector.empty, Vector.empty, Candidate.Offset(0), None)
    val document = writeToString(page)
    assertEquals(readFromString[Candidate.Listed](document), page)
    assert(document.contains("\"candidates\":[]"), document)
    assert(document.contains("\"counts\":[]"), document)
    assert(document.contains("\"goal\":null"), document)
    val input = readFromString[Worklist.New]("{\"text\":\"Synthetic item\"}")
    assertEquals(input.topic, None)
    assertEquals(input.status, None)

  test("an answer from a fetcher no installed plugin has renders its id as not installed, beside the installed ones"):
    def answer(fetcher: Research.Provider, standing: Standing): Research.Answer =
      Research.Answer(
        fetcher,
        standing,
        Research.Said.NotHeld,
        Problem(Problem.Group("acquire"), Problem.Case("NotHeld"), Problem.Text("no copy"))
      )
    val history = Research.History(
      Worklist.Id(7),
      Worklist.Text("Get 10.5555/zq"),
      Research.Verdict.Borrow,
      Vector(
        Research.Attempt(
          Worklist.At.lift.carried(Moment.at("2026-12-01T00:00:00Z")),
          Research.Trigger.Recheck,
          Research.Generation("g"),
          Research.Outcome.NoCopy,
          Vector(
            answer(Research.Provider("zq-gone"), Standing.NotInstalled),
            answer(Research.Provider("unpaywall"), Standing.Installed(Standing.Plugin("oa-unpaywall"))),
            answer(Research.Provider("pmc-text"), Standing.Known(Standing.Plugin("pmc")))
          ),
          None
        )
      )
    )
    val rendered = AcquisitionOperations.markdown(AcquisitionOperations.Why, Worklist.Id(7), history).shown
    assert(rendered.contains("  - zq-gone (not installed): NotHeld — no copy"), rendered)
    assert(rendered.contains("  - unpaywall (oa-unpaywall): NotHeld"), rendered)
    assert(rendered.contains("  - pmc-text (pmc, not loaded): NotHeld"), rendered)
    assertEquals(readFromString[Research.History](writeToString[Research.History](history)), history)
    val reason = Worklist.Reason.checked(history.attempts).fold("")(_.shown)
    assert(reason.contains("zq-gone (not installed): no copy"), reason)
    assert(reason.contains("unpaywall (oa-unpaywall): no copy"), reason)

  test("an unreadable stored attempt renders as unreadable with its stored words, and its check says so"):
    val at = Worklist.At.lift.carried(Moment.at("2026-12-01T00:00:00Z"))
    val attempt = Research.Attempt(
      at,
      Research.Trigger.Unreadable,
      Research.Generation("g"),
      Research.Outcome.Unreadable(
        Research.Word("zq-trigger"),
        Research.Word("no-copy"),
        NonEmptyVector.one(Problem(Problem.Group("database"), Problem.Case("Unreadable"), Problem.Text("answers")))
      ),
      Vector.empty,
      None
    )
    val history =
      Research.History(Worklist.Id(8), Worklist.Text("Get 10.5555/zq"), Research.Verdict.Borrow, Vector(attempt))
    val rendered = AcquisitionOperations.markdown(AcquisitionOperations.Why, Worklist.Id(8), history).shown
    assert(rendered.contains("unreadable: trigger 'zq-trigger', outcome 'no-copy' — answers"), rendered)
    assertEquals(
      Worklist.Check.of(Worklist.Id(8), Vector(attempt), Worklist.Tries(1)).map(_.outcome),
      Some(Worklist.Status("unreadable"))
    )

  test("the research state groups the owner's items by what to do and the agents' by when, each item once"):
    val now = Worklist.At.lift.carried(Moment.at("2026-12-01T12:00:00Z"))
    val soon = Worklist.At.lift.carried(Moment.at("2026-12-01T14:00:00Z"))
    val later = Worklist.At.lift.carried(Moment.at("2026-12-05T00:00:00Z"))
    def acquisition(id: Worklist.Id, verdict: Research.Verdict): Research.Item =
      Research.Item.Acquisition(
        id,
        Worklist.Text("Get a synthetic atlas\nsecond line"),
        verdict,
        None,
        Worklist.Tries(1),
        None,
        None
      )
    val items = Vector(
      acquisition(Worklist.Id(1), Research.Verdict.Unchecked(later)),
      Research.Item.Task(Worklist.Id(2), Worklist.Text("Read the atlas"), Research.Actor.Owner, None, None),
      acquisition(Worklist.Id(3), Research.Verdict.NoIdentifier),
      acquisition(Worklist.Id(4), Research.Verdict.Retrying(Candidate.Count(2), soon, Vector.empty)),
      Research.Item
        .PausedRun(Worklist.Job("run-7"), Worklist.Label("enrich-source"), None, None, Research.Actor.Agents),
      Research.Item.Task(Worklist.Id(5), Worklist.Text("Let the agents tidy"), Research.Actor.Agents, None, None)
    )
    val state = Research.State(Research.Totals(Candidate.Count(2), Candidate.Count(4)), items, now)
    val grouped = state.steps.flatMap(state.taking) ++ state.whens.flatMap(state.due)
    assertEquals(grouped.sortBy(_.toString), items.sortBy(_.toString))
    assertEquals(state.steps, Vector(Research.Step.AddIdentifier, Research.Step.DoTask))
    assertEquals(state.whens, Vector(Research.When.Now, Research.When.Today, Research.When.Later))
    assertEquals(state.due(Research.When.Today).map(_.next), Vector(Some(soon)))
    val rendered = AcquisitionOperations.markdown(AcquisitionOperations.State, (None, None, None), state).shown
    val lines = rendered.linesIterator.toVector
    assertEquals(lines.head, "### Research state: 2 wait for you · 4 the agents will handle")
    assert(lines.indexOf("#### Waiting for you") < lines.indexOf("**Add an identifier**"), rendered)
    assert(lines.indexOf("**Do a task**") < lines.indexOf("#### The agents will handle"), rendered)
    assert(lines.contains("- task #2: Read the atlas"), rendered)
    assert(lines.contains("- run run-7 (enrich-source) paused"), rendered)
    assert(lines.exists(_.startsWith("- acquisition #3: Get a synthetic atlas — No DOI")), rendered)
    assert(!rendered.contains("second line"), rendered)
    val empty = Research.State(Research.Totals(Candidate.Count(0), Candidate.Count(0)), Vector.empty, now)
    assert(
      AcquisitionOperations
        .markdown(AcquisitionOperations.State, (None, None, None), empty)
        .shown
        .contains("_Nothing waits for you._")
    )
