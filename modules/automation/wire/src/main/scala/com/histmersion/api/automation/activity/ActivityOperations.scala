package com.histmersion
package api.automation.activity

import api.automation.activity.ActivityPage.Entry.Kind
import api.kernel.Markdown
import api.kernel.operation.{
  Catalogue,
  Command,
  Exchange,
  Input,
  Operation,
  Output,
  Permission,
  Rendered,
  Requires,
  Surfaces
}
import kernel.boundary.json.NewtypeJson.given
import kernel.boundary.text.Show.shown

import sttp.tapir.query

sealed trait ActivityOperations[I, O]

object ActivityOperations extends Catalogue[ActivityOperations], Rendered[ActivityOperations]:
  case object Page extends ActivityOperations[ActivityPage.Asked, ActivityPage] with Requires[Permission.ResearchRead]

  def operations: Vector[Catalogue.Declared[ActivityOperations, ?, ?]] = Vector(declare(Page))

  override def words[I, O](declared: ActivityOperations[I, O]): Vector[Command.Word] = declared match
    case Page => Vector(Command.Word("activity"))

  override def guidance[I, O](declared: ActivityOperations[I, O]): Option[Operation.Guidance] = declared match
    case Page =>
      Some(
        Operation.Guidance(
          "What the agents, the server and the person did, as one list, newest first (by time, then by key): " +
            "agent runs, background jobs, worklog notes and the approvals a person decided. Filters: `show` " +
            "(all, the default; running — runs and jobs going now; agents — runs and the notes they wrote; jobs — " +
            "jobs and the notes they wrote; yours — your decisions; problems — failed runs and jobs), `goal` (a " +
            "research goal's slug: its runs, notes and decisions), `since` (a date, an ISO instant, or 7d / 12h / " +
            "30m ago), `limit` (default 30), `before` (the cursor the last page gave, for the next older page). " +
            "The counts are the runs and jobs running now and those that failed in the last seven days."
        )
      )

  def operation[I, O](declared: ActivityOperations[I, O]): Operation[I, O] = declared match
    case Page =>
      Operation(
        id = Operation.Id("activity"),
        summary =
          Operation.Summary("runs, jobs, worklog notes and decisions as one list, newest first, a page at a time"),
        surfaces = Surfaces.All,
        exchange = Exchange.get(asked.at("api", "activity"), Output.body(Operation.json[ActivityPage]))
      )

  def markdown[I, O](declared: ActivityOperations[I, O], asked: I, answer: O): Markdown = declared match
    case Page =>
      val rows = answer.entries.map(line)
      val counts =
        s"_running now: ${answer.counts.running.shown} · failed in the last 7 days: ${answer.counts.problemsWeek.shown}_"
      val head = if rows.isEmpty then Vector("_No activity._") else rows
      val more = answer.next.map(cursor => s"_older activity: before=${cursor.shown}_").toVector
      Markdown.lines(Vector(counts, "") ++ head ++ (if more.isEmpty then Vector.empty else "" +: more))

  private def line(entry: ActivityPage.Entry): String =
    val minute = entry.at.shown.take(16).replace('T', ' ')
    val what = entry.what.fold("")(_.shown)
    val subject = entry.citekey.map(_.shown).orElse(entry.target.map(_.shown)).fold("")(value => s" — $value")
    val (label, headline, going) = entry.kind match
      case Kind.Run      => ("Agent work", what + subject, true)
      case Kind.Job      => ("Background job", what + subject, true)
      case Kind.Log      => ("Note", entry.text.fold("")(_.shown), false)
      case Kind.Decision =>
        val outcome = entry.state.fold("")(state => s" (${state.shown})")
        ("You decided", what + outcome + entry.text.fold("")(text => s" — ${text.shown}"), false)
    val id = entry.job.filter(_ => going).fold("")(job => s" `${job.shown.take(8)}`")
    val state = entry.state.filter(_ => going).fold("")(value => s" · ${value.shown}")
    val error = entry.error.fold("")(text => s" — ${text.shown.take(160)}")
    val refs = entry.goal.map(goal => s"goal ${goal.shown}").toVector ++
      entry.article.map(article => s"article ${article.shown}") ++
      entry.approval.map(approval => s"approval #${approval.shown}")
    val referred = if refs.isEmpty then "" else s" _(${refs.mkString(", ")})_"
    s"- $minute · **$label**$id · ${headline.replace('\n', ' ').take(200)}$state$error$referred"

  private def asked: Input[ActivityPage.Asked] =
    Input
      .quintuple(
        Input.query(
          query[Option[ActivityPage.Show]]("show")
            .description("all (the default), running, agents, jobs, yours or problems")
        ),
        Input.query(
          query[Option[ActivityPage.Since]]("since").description("from: an ISO instant, a date, or 7d / 12h / 30m ago")
        ),
        Input.query(
          query[Option[ActivityPage.Goal]]("goal")
            .description("one research goal's slug: its runs, notes and decisions")
        ),
        Input.query(query[Option[ActivityPage.Limit]]("limit").description("entries per page (default 30)")),
        Input.query(
          query[Option[ActivityPage.Cursor]]("before").description("the next older page: the cursor the last page gave")
        )
      )
      .map(tuple =>
        ActivityPage.Asked(show = tuple._1, since = tuple._2, goal = tuple._3, limit = tuple._4, before = tuple._5)
      )(asked => (asked.show, asked.since, asked.goal, asked.limit, asked.before))
