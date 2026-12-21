package com.histmersion
package domain.automation.agents

import domain.kernel.problem.{Outcome, Problem as KernelProblem}
import kernel.Newtype
import util.jobs.RunJobs
import util.nonempty.NonEmptyVector

import io.github.iltotore.iron.constraint.any.Pure
import io.github.iltotore.iron.constraint.numeric.Greater

import java.time.Duration

object RunWatchdog:
  final case class Settings(
      stall: Duration,
      resume: Duration,
      maximum: Maximum,
      heartbeat: Duration,
      interruptedResume: Duration
  )

  type Maximum = Maximum.T
  object Maximum extends Newtype[Int, Greater[0]]:
    private[RunWatchdog] def exhausted(maximum: Maximum, times: Times): Boolean = Times.count(times) >= unwrap(maximum)

  type Times = Times.T
  object Times extends Newtype[Int, Pure]:
    private[RunWatchdog] def of(previous: Vector[RunJobs.Warning]): Times = carry(previous.size + 1)
    private[RunWatchdog] def count(times: Times): Int = unwrap(times)

  type Minutes = Minutes.T
  object Minutes extends Newtype[Long, Pure]:
    private[RunWatchdog] def of(period: Duration): Minutes = carry(period.toMinutes)
    private[RunWatchdog] def count(minutes: Minutes): Long = unwrap(minutes)

  final case class Stalled(seq: Checkpoint.Seq, minutes: Minutes, times: Times, maximum: Maximum) extends KernelProblem
      derives CanEqual:
    def outcome: Outcome = Outcome.Unavailable

  final case class Decision(halt: RunSteps.Halt, warning: RunJobs.Warning, resumeAt: Option[RunJobs.Stamp])

  def check(
      record: RunService.Record,
      beat: Engine.Control.Beat,
      now: RunJobs.Stamp,
      settings: Settings
  ): Option[Decision] =
    val elapsed = RunJobs.Stamp.elapsed(since = beat.at, now = now)
    Option.when(elapsed.compareTo(settings.stall) > 0) {
      val times = Times.of(RunJobs.Warning.matching(record.row.observed.warnings, Words.prefix(beat.seq)))
      val problem = Stalled(beat.seq, Minutes.of(elapsed), times, settings.maximum)
      if Maximum.exhausted(settings.maximum, times) then
        Decision(RunSteps.Halt.Fail(NonEmptyVector.one(problem)), Words.warning(problem), None)
      else
        Decision(
          RunSteps.Halt.Pause(NonEmptyVector.one(problem)),
          Words.warning(problem),
          Some(RunJobs.Stamp.after(now, settings.resume))
        )
    }

  private object Words extends Newtype[String, Pure]:
    def prefix(seq: Checkpoint.Seq): RunJobs.Warning =
      RunJobs.Warning.lift.carried(carry(s"stalled at step ${Checkpoint.Seq.number(seq)} "))

    def warning(problem: Stalled): RunJobs.Warning =
      RunJobs.Warning.lift.carried(
        carry(
          s"stalled at step ${Checkpoint.Seq.number(problem.seq)} (${Times.count(problem.times)}x): " +
            s"no sign of life for ${Minutes.count(problem.minutes)} min; its processes were killed"
        )
      )
