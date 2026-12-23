package com.histmersion
package server

import domain.automation.agents.{Engine, RunErrors as Encoding, RunFault, RunSteps, RunWatchdog, StepAttempt}
import domain.kernel.entity.IdSource
import domain.kernel.problem.{Problem, Problems}
import domain.library.workflows.EnrichmentCheck
import kernel.Newtype
import kernel.boundary.json.NewtypeJson.given
import kernel.boundary.text.Show.shown
import operations.registry.Answers
import util.jobs.RunJobs
import util.jobs.stored.StoredEntry
import util.nonempty.NonEmptyVector

import com.github.plokhotnyuk.jsoniter_scala.core.{readFromString, writeToString, JsonValueCodec}
import hearth.kindlings.jsoniterjson.Json
import hearth.kindlings.jsoniterjson.codec.JsonCodec.jsonValueCodec
import io.github.iltotore.iron.constraint.any.Pure
import scribe.Logger

import java.util.Locale

final class RunErrors(answers: Answers, ids: IdSource) extends Encoding:
  def entries(problems: Problems): RunJobs.Entries = halted(RunSteps.Halt.Fail(problems))

  def failed(problems: Problems): StepAttempt.Error =
    StepAttempt.Error.lift.carried(
      RunErrors.Words.of(problems.toVector.map(problem => answers.wire(problem).text.shown).mkString("; "))
    )

  def unexpected(failure: Throwable): Problems =
    val problem = RunFault(ids.next[RunFault]())
    Logger.root.error(s"unhandled run fault ${problem.id.shown}", failure)
    NonEmptyVector.one(problem)

  def interrupted: RunJobs.Entries = StoredEntry.written(Vector(RunErrors.interrupted))

  def halted(halt: RunSteps.Halt): RunJobs.Entries = halt match
    case RunSteps.Halt.Wait(approval) =>
      StoredEntry.written(
        Vector(
          RunErrors.entry(
            StoredEntry.Case("Waiting"),
            Json.obj("approval" -> RunErrors.json(approval)),
            RunErrors.Words.of(s"approval ${approval.shown} waits for a person")
          )
        )
      )
    case RunSteps.Halt.Cancel =>
      StoredEntry.written(
        Vector(
          RunErrors.entry(
            StoredEntry.Case("Cancelled"),
            Json.obj("by" -> Json.fromString("Person")),
            RunErrors.Words.of("cancelled by person")
          )
        )
      )
    case RunSteps.Halt.Pause(problems, _) =>
      problems.toVector match
        case Vector(Engine.Refused.Interrupted) =>
          StoredEntry.written(
            Vector(
              RunErrors.paused(
                RunErrors.Cause("Interrupted"),
                RunErrors.interrupted
              )
            )
          )
        case Vector(Engine.Refused.Requested) =>
          StoredEntry.written(
            Vector(
              RunErrors.paused(
                RunErrors.Cause("Requested"),
                RunErrors.entry(
                  StoredEntry.Case("Paused"),
                  Json.obj("reason" -> Json.fromString("Requested"), "until" -> Json.Null),
                  RunErrors.Words.of("paused on request")
                )
              )
            )
          )
        case Vector(Engine.Refused.Unstarted) =>
          StoredEntry.written(
            Vector(
              RunErrors.paused(
                RunErrors.Cause("Requested"),
                RunErrors.entry(
                  StoredEntry.Case("Unstarted"),
                  Json.obj(),
                  RunErrors.Words.of("paused before it started")
                )
              )
            )
          )
        case Vector(stalled: RunWatchdog.Stalled) =>
          StoredEntry.written(
            Vector(
              RunErrors.paused(
                RunErrors.Cause("Stalled"),
                RunErrors.stalled(stalled, RunErrors.Mode.Resumable)
              )
            )
          )
        case _ => other(problems)
    case RunSteps.Halt.Fail(problems) =>
      problems.toVector match
        case Vector(stalled: RunWatchdog.Stalled) =>
          StoredEntry.written(Vector(RunErrors.stalled(stalled, RunErrors.Mode.Terminal)))
        case _ => other(problems)

  private def other(problems: Problems): RunJobs.Entries = StoredEntry.written(problems.toVector.map(stored))

  private def stored(problem: Problem): StoredEntry = problem match
    case RunSteps.Refused.Declined(name, _, problems) =>
      val children = problems.toVector.map(stored)
      RunErrors.entry(
        StoredEntry.Case("AtStep"),
        Json.obj(
          "step" -> RunErrors.json(name),
          "failure" -> Json.obj("Declined" -> Json.obj("problems" -> Json.fromValues(children.map(RunErrors.json(_)))))
        ),
        RunErrors.Words.of(children.map(_.text.shown).mkString("; "))
      )
    case quote @ EnrichmentCheck.Refused.QuoteNotInWindow(at, best) =>
      StoredEntry(
        StoredEntry.Group("Content"),
        StoredEntry.Case("Proposal"),
        Json.obj(
          "at" -> RunErrors.json(at),
          "rule" -> Json.obj("QuoteInWindow" -> Json.obj("best" -> RunErrors.json(best)))
        ),
        StoredEntry.Text.lift.carried(EnrichmentCheck.Refused.sentence(quote))
      )
    case _ => ordinary(problem)

  private def ordinary(problem: Problem): StoredEntry =
    val wire = answers.wire(problem)
    val data = problem match
      case fault: RunFault => Json.obj("id" -> RunErrors.json(fault.id))
      case _               => Json.obj("text" -> RunErrors.json(wire.text))
    StoredEntry(
      problem match
        case _: RunFault => StoredEntry.Group("Internal")
        case _           => StoredEntry.Group("Stored"),
      problem match
        case _: RunFault => StoredEntry.Case("Unexpected")
        case _           => StoredEntry.Case("Unrecognised"),
      data,
      StoredEntry.Text.lift.carried(wire.text)
    )

object RunErrors:
  private enum Mode:
    case Resumable, Terminal

  private object Cause extends Newtype[String, Pure]
  private object Words extends Newtype[String, Pure]:
    def of(text: String): T = carry(text)

  private def json[A: JsonValueCodec](value: A): Json = readFromString[Json](writeToString(value))

  private def entry(kind: StoredEntry.Case, data: Json, words: Words.T): StoredEntry =
    StoredEntry(StoredEntry.Group("Run"), kind, data, StoredEntry.Text.lift.carried(words))

  private def interrupted: StoredEntry = entry(
    StoredEntry.Case("Interrupted"),
    Json.obj(),
    Words.of("interrupted by a restart")
  )

  private def paused(cause: Cause.T, why: StoredEntry): StoredEntry = entry(
    StoredEntry.Case("Halted"),
    Json.obj("cause" -> json(cause), "why" -> json(why)),
    Words.of(s"${cause.shown.toLowerCase(Locale.ROOT)}: ${why.text.shown}")
  )

  private def stalled(problem: RunWatchdog.Stalled, mode: Mode): StoredEntry =
    val stopped = mode match
      case Mode.Resumable =>
        Json.obj(
          "Silent" -> Json.obj(
            "minutes" -> json(problem.minutes),
            "of" -> json(problem.maximum),
            "stall" -> json(problem.times),
            "step" -> json(problem.seq)
          )
        )
      case Mode.Terminal =>
        Json.obj(
          "Stalled" -> Json.obj(
            "minutes" -> json(problem.minutes),
            "step" -> json(problem.seq),
            "times" -> json(problem.times)
          )
        )
    val text = mode match
      case Mode.Resumable =>
        s"no sign of life for ${problem.minutes.shown} min at step ${problem.seq.shown} " +
          s"(stall ${problem.times.shown} of ${problem.maximum.shown})"
      case Mode.Terminal =>
        s"stalled ${problem.times.shown} times at step ${problem.seq.shown} " +
          s"(no sign of life for ${problem.minutes.shown} min each time; agents.watchdog)"
    entry(StoredEntry.Case("Stopped"), Json.obj("stop" -> stopped), Words.of(text))
