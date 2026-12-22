package com.histmersion
package domain.automation.agents

import util.jobs.RunJobs

trait RunErrors extends RunSteps.Errors:
  def halted(halt: RunSteps.Halt): RunJobs.Entries
  def interrupted: RunJobs.Entries
