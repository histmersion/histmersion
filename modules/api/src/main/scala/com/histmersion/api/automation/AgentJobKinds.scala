package com.histmersion
package api.automation
import com.histmersion.api.jobs.JobInfo
import com.histmersion.api.jobs.JobKindEntry
import com.histmersion.api.jobs.JobKinds
import com.histmersion.api.jobs.JobKindMeaning

object AgentJobKinds:
  val Agent: JobKindEntry =
    JobKindEntry.of(
      JobInfo.Kind("agent"),
      JobKinds.Wire("Agent run"),
      JobKindMeaning("An agent run; the agent runs window shows its steps."),
      ownControl = JobKindEntry.OfOwnControl.OwnControl
    )
