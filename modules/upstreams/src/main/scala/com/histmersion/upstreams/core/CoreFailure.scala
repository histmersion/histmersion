package com.histmersion
package upstreams.core
import com.histmersion.util.problem.Problem

import io.github.iltotore.iron.constraint.any.Pure
enum CoreFailure:
  case Skipped(why: Problem)

  case Failed(why: Problem)

  def message: Problem = this match
    case Skipped(why) => why
    case Failed(why)  => why
