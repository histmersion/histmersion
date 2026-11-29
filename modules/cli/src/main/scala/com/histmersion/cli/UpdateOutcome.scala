package com.histmersion
package cli
import com.histmersion.util.problem.Problem

import scala.jdk.CollectionConverters.*
import io.github.iltotore.iron.constraint.any.Pure

enum UpdateOutcome derives CanEqual:
  case Change(changes: List[Calibre.Change])
  case Applied(changes: List[Calibre.Change])
  case Failed(changes: List[Calibre.Change], reason: Problem)
  case UpToDate

  case Shared

  case Missing

  case Refused(reason: Problem)
