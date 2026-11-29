package com.histmersion
package plugins.calibre
import com.histmersion.util.problem.Problems

import io.github.iltotore.iron.constraint.any.Pure

enum UpdateOutcome:
  case Change(changes: List[Calibre.Change])
  case Applied(changes: List[Calibre.Change])
  case Failed(changes: List[Calibre.Change], reason: Problems)
  case UpToDate

  case Shared

  case Missing

  case Refused(reason: Problems)
