package com.histmersion
package domain.library.ingest

import util.jobs.Job

object IngestJobKinds:
  def Ingest: Job.Kinds.Unstoppable = Job.Kinds.Unstoppable(Job.Kind("ingest"), Job.Kinds.Name("Bring in a source"))

  def Reocr: Job.Kinds.Unstoppable =
    Job.Kinds.Unstoppable(Job.Kind("reocr"), Job.Kinds.Name("Read a source's text again"))
