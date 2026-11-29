package com.histmersion
package domain.automation.goals

import com.histmersion.domain.automation.Goal
import com.histmersion.domain.research.Slug

trait ObjectiveProgress:
  def linked(): Map[Goal.Slug, List[Slug]]

  def finished(): Set[Slug]
