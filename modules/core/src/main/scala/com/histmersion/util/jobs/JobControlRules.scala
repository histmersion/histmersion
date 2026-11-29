package com.histmersion
package util.jobs
import com.histmersion.util.problem.Problem
import com.histmersion.util.problem.Problem.{Conflict, Raw}

import com.histmersion.api.jobs.{JobInfo, JobState}
import io.github.iltotore.iron.constraint.any.Pure
import com.histmersion.api.jobs.JobKinds
import com.histmersion.api.jobs.JobActions
import com.histmersion.api.RegisteredJobKinds
import com.histmersion.lint.{tolerated, LintRule}

object JobControlRules:

  @tolerated(LintRule.G3Misplaced, "pending G3 (a function about a type lives on the type)")
  def stoppable(kind: JobKinds.Wire): Boolean = JobActions.Stoppable.contains(kind)

  @tolerated(LintRule.BooleanParam, "pending ADR 0027 (a state is an enum, not a Boolean)")
  @tolerated(LintRule.G3Misplaced, "pending G3 (a function about a type lives on the type)")
  def decide(job: JobInfo, action: JobAction, resumable: Boolean): Either[Problem, JobControlStep] =
    def refused(control: Conflict.Control): Either[Problem, JobControlStep] =
      Left(Conflict.Job(Raw.of(job.id), Conflict.State.of(job.status), control))
    if RegisteredJobKinds.all.ownControl(job.kind) then Right(JobControlStep.Run(action))
    else if !stoppable(job.kind) then refused(Conflict.Control.OnePiece(Raw.of(job.kind)))
    else
      (action, JobState.parse(job.status)) match
        case (_, None)                                  => refused(Conflict.Control.Unrecognised)
        case (_, Some(s)) if s.isTerminal               => refused(Conflict.Control.Ended)
        case (JobAction.Pause, Some(JobState.Running))  => Right(JobControlStep.RequestStop(JobStop.Pause))
        case (JobAction.Pause, Some(JobState.Paused))   => refused(Conflict.Control.AlreadyPaused)
        case (JobAction.Pause, Some(_))                 => refused(Conflict.Control.NotStarted)
        case (JobAction.Cancel, Some(JobState.Running)) => Right(JobControlStep.RequestStop(JobStop.Cancel))
        case (JobAction.Cancel, Some(_))                => Right(JobControlStep.CancelNow)
        case (JobAction.Resume, Some(JobState.Paused))  =>
          if resumable then Right(JobControlStep.Resume)
          else refused(Conflict.Control.PausedBeforeRestart)
        case (JobAction.Resume, Some(_)) => refused(Conflict.Control.NotPaused)

  @tolerated(LintRule.G3Misplaced, "pending G3 (a function about a type lives on the type)")
  @tolerated(LintRule.G44, "pending G44 (raw value only in the newtype's companion or at a lifted boundary)")
  def stoppedLine(stop: JobStop, last: Option[JobInfo.Progress]): JobInfo.Progress =
    val what = stop match
      case JobStop.Pause  => "paused"
      case JobStop.Cancel => "cancelled"
    JobInfo.Progress(last.map(_.value.trim).filter(_.nonEmpty).fold(what)(l => s"$what after: $l"))

  val CancelledByPerson = "cancelled by a person"
