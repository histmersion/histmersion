package com.histmersion
package domain.automation.worklists

import com.histmersion.util.problem.Problem

enum QueueError:
  case NotFound(id: QueueItemId)

  def problem: Problem = this match
    case NotFound(id) => Problem.NotFound.Entity(Problem.TypeName.of(QueueItemId), Problem.Raw.of(id))
