package com.histmersion
package server

import domain.automation.autopilot.AutopilotControllers
import domain.automation.managers.Manager
import domain.automation.subjects.{Autopilot, SubjectService}
import domain.kernel.problem.Problems
import domain.library.acquisition.Recheck
import util.runtime.Live

import java.time.Clock

final class AutopilotIngests(subjects: SubjectService, schedule: Live[Recheck.Schedule], clock: Clock)
    extends AutopilotControllers.Ingests:
  def today: Either[Problems, AutopilotControllers.Ingested] =
    subjects.allowance(Autopilot.Time.lift.rewrapped(Manager.Time.at(clock))).map { facts =>
      val shared = schedule.current
      AutopilotControllers.Ingested(
        today = facts.ingested,
        cap = Autopilot.Count.cap(
          base = shared.ingestCap,
          backlog = facts.backlog,
          share = shared.backlogShare,
          ceiling = shared.ingestCeiling
        ),
        backlog = facts.backlog
      )
    }
