package com.histmersion
package domain.automation.agents

import domain.automation.stored.Failure
import util.jobs.RunJobs

final class StoredStepFailures extends StepJournal.Failures:
  def written(error: StepAttempt.Error): RunJobs.Entries = RunJobs.Entries.lift.carried(Failure.Document.of(error))
  def read(document: RunJobs.Entries): Option[StepAttempt.Error] =
    Failure.Document.read(Failure.Document.lift.carried(document))
