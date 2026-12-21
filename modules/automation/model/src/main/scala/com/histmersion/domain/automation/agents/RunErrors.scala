package com.histmersion
package domain.automation.agents

import util.jobs.RunJobs

trait RunErrors:
  def halted(halt: RunSteps.Halt): RunJobs.Entries
  def interrupted: RunJobs.Entries
