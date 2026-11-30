package com.histmersion
package domain.automation.goals

import hearth.kindlings.optics.syntax.*
import com.histmersion.domain.automation.goals.Stage
import com.histmersion.domain.ActiveGoals.Rationale
import com.histmersion.domain.ActiveGoals

enum Fit:
  case Finished
  case Candidate(stage: Stage)
  case Waits(code: Fit.Waits.Code, why: Rationale)

object Fit:
  object Waits:
    export ActiveGoals.WaitCode as Code
