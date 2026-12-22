package com.histmersion
package domain.automation.agents

import util.jobs.RunJobs

import java.time.Duration

final case class RunRetention(keep: Duration, every: Duration) derives CanEqual:
  def before(now: RunJobs.Stamp): RunJobs.Stamp = RunJobs.Stamp.after(now, keep.negated())
