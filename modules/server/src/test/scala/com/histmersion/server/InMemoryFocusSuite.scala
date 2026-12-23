package com.histmersion
package server

import domain.automation.focus.FocusService
import domain.automation.subjects.Goal
import util.database.SharedMemory

final class InMemoryFocusSuite extends FocusServiceContract:
  protected def withFocus[A](goals: Vector[Goal.Slug])(use: FocusService => A): A =
    use(FocusService.InMemory(SharedMemory().cell(FocusService.State.empty), TestComposition.clock))
