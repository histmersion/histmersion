package com.histmersion
package domain.catalogue.events

import domain.kernel.problem.Problems
import util.jobs.Job
import util.nonempty.NonEmptyVector

object EventsJobKinds:
  def EventsImport: Job.Kinds.Entry =
    Job.Kinds.Entry(
      Job.Kind("events-import"),
      Job.Kinds.Name("Import events"),
      Job.Kinds.Stoppable.Yes
    )

  def EventsRederive: Job.Kinds.Entry =
    Job.Kinds.Entry(
      Job.Kind("events-rederive"),
      Job.Kinds.Name("Re-date events"),
      Job.Kinds.Stoppable.No
    )

  def EventsCandidates: Job.Kinds.Entry =
    Job.Kinds.Entry(
      Job.Kind("events-candidates"),
      Job.Kinds.Name("Find sources for events"),
      Job.Kinds.Stoppable.No
    )

  def staticControls: Vector[Job.Control] = Vector(new Static(EventsRederive), new Static(EventsCandidates))

  private final class Static(entry: Job.Kinds.Entry) extends Job.Control:
    def definition: Job.Kinds.Entry = entry
    def control(job: Job, action: Job.Control.Action): Either[Problems, Job] =
      Left(
        NonEmptyVector.one(Job.Control.Problem.Refused(job.id, action, Job.Control.Refusal.NotStoppable))
      )
