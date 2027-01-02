package com.histmersion
package api.log

import api.kernel.Markdown
import api.kernel.operation.{
  Catalogue,
  Command,
  Exchange,
  Input,
  Operation,
  Output,
  Permission,
  Rationale,
  Rendered,
  Requires,
  Surface,
  Surfaces
}
import kernel.boundary.json.NewtypeJson.given
import util.nonempty.NonEmptyVector

import sttp.tapir.{path, query}

sealed trait LogOperations[I, O]

object LogOperations extends Catalogue[LogOperations], Rendered[LogOperations]:
  case object Events extends LogOperations[LogPage.Asked, LogPage] with Requires[Permission.SettingsRead]
  case object AroundProblem extends LogOperations[LogEvent.ProblemId, LogPage] with Requires[Permission.SettingsRead]

  def operations: Vector[Catalogue.Declared[LogOperations, ?, ?]] =
    val events: Catalogue.Declared[LogOperations, ?, ?] = declare(Events)
    val around: Catalogue.Declared[LogOperations, ?, ?] = declare(AroundProblem)
    Vector(events, around)

  override def words[I, O](declared: LogOperations[I, O]): Vector[Command.Word] = declared match
    case Events        => Vector(Command.Word("log"))
    case AroundProblem => Vector(Command.Word("log"), Command.Word("problem"))

  override def guidance[I, O](declared: LogOperations[I, O]): Option[Operation.Guidance] = declared match
    case Events =>
      Some(
        Operation.Guidance(
          "The structured log: what happened, step by step — answered requests and those a client abandoned, MCP tool calls, provider calls, " +
            "problems and every database write statement — each with the trace that links the steps of one " +
            "request or job. Filters: `trace` (an answer's Histmersion-Trace), `job`, `run` (an agent run's id), " +
            "`source` (citekey), `problem` (an id an answer named; alone: every step of the trace it was raised " +
            "in), `label` (a client's Histmersion-Trace-Label), `kind` (one of RequestAnswered, RequestAbandoned, " +
            "RequestsCounted, " +
            "ProviderCalled, Written, ProblemRaised, Lost, ToolCalled, WritesCounted), " +
            "`since` / `until` (a date, an ISO instant, or 7d / 12h / 30m ago), `limit` (default 100, at most " +
            "1000), `before` (the cursor for the next older page), `from` (database, the default, falling back " +
            "to the file; or file). Use to answer \"what happened to job X / source Y / request Z\"."
        )
      )
    case AroundProblem => None

  def operation[I, O](declared: LogOperations[I, O]): Operation[I, O] = declared match
    case Events =>
      Operation(
        id = Operation.Id("log"),
        summary = Operation.Summary(
          "the structured log, newest first: requests, provider calls, problems and database writes"
        ),
        surfaces = Surfaces.All,
        exchange = Exchange.get(asked.at("api", "log"), Output.body(Operation.json[LogPage]))
      )
    case AroundProblem =>
      Operation(
        id = Operation.Id("log_problem"),
        summary = Operation.Summary("every step of the trace a problem was raised in, oldest first"),
        surfaces = Surfaces.Only(
          NonEmptyVector.of(Surface.Rest, Surface.Cli),
          Rationale("an agent asks the log tool with problem alone, which answers the same page")
        ),
        exchange = Exchange.get(
          Input.capture(path[LogEvent.ProblemId]("id")).at("api", "problems"),
          Output.body(Operation.json[LogPage])
        )
      )

  def markdown[I, O](declared: LogOperations[I, O], asked: I, answer: O): Markdown = declared match
    case Events        => LogMarkdown.page(answer)
    case AroundProblem => LogMarkdown.page(answer)

  private def kinds: Vector[String] =
    Vector(
      "RequestAnswered",
      "RequestAbandoned",
      "RequestsCounted",
      "ProviderCalled",
      "Written",
      "ProblemRaised",
      "Lost",
      "ToolCalled",
      "WritesCounted"
    )

  private def asked: Input[LogPage.Asked] =
    Input
      .pair(
        Input.sextuple(
          Input.query(
            query[Option[LogEvent.Trace]]("trace").description("one trace: every step of one request or job")
          ),
          Input.query(
            query[Option[LogEvent.Label]]("label")
              .description("the label a client gave its calls (Histmersion-Trace-Label)")
          ),
          Input.query(query[Option[LogEvent.Key]]("job").description("steps concerning this job")),
          Input.query(query[Option[LogEvent.Key]]("run").description("steps concerning this agent run")),
          Input.query(query[Option[LogEvent.Key]]("source").description("steps concerning this source (its citekey)")),
          Input.query(
            query[Option[LogEvent.ProblemId]]("problem").description("steps concerning this problem (its id)")
          )
        ),
        Input.sextuple(
          Input.query(query[Option[LogPage.Kind]]("kind").description(s"one of: ${kinds.mkString(", ")}")),
          Input.query(
            query[Option[LogPage.Bound]]("since").description("from: an ISO instant, a date, or 7d / 12h / 30m ago")
          ),
          Input.query(query[Option[LogPage.Bound]]("until").description("up to: an ISO instant or a date")),
          Input.query(query[Option[LogPage.Limit]]("limit").description("events per page (default 100, at most 1000)")),
          Input.query(
            query[Option[LogPage.Cursor]]("before").description("the next older page: the cursor the last page gave")
          ),
          Input.query(
            query[Option[LogPage.From]]("from")
              .description("database (the default; the file when the database cannot answer) or file")
          )
        )
      )
      .map(tuple =>
        LogPage.Asked(
          trace = tuple._1._1,
          label = tuple._1._2,
          job = tuple._1._3,
          run = tuple._1._4,
          source = tuple._1._5,
          problem = tuple._1._6,
          kind = tuple._2._1,
          since = tuple._2._2,
          until = tuple._2._3,
          limit = tuple._2._4,
          before = tuple._2._5,
          from = tuple._2._6
        )
      )(asked =>
        (
          (asked.trace, asked.label, asked.job, asked.run, asked.source, asked.problem),
          (asked.kind, asked.since, asked.until, asked.limit, asked.before, asked.from)
        )
      )
