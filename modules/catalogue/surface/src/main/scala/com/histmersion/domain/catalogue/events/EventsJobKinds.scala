package com.histmersion
package domain.catalogue.events

import util.jobs.Job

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
      Job.Kinds.Stoppable.Yes
    )
