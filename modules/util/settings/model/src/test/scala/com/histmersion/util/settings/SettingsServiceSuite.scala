package com.histmersion.util.settings

import com.histmersion.domain.kernel.problem.Problems
import com.histmersion.util.nonempty.NonEmptyVector

final class SettingsServiceSuite extends SettingsServiceContract:
  def service(state: SettingsService.State): SettingsService =
    SettingsService(
      new SettingsSource:
        def catalogue: Catalogue = state.catalogue
        def file: Page.File = state.header.file
        def setup: Page.Setup = state.header.setup
        def readings: Either[Problems, Vector[Setting.Reading]] = Right(state.readings)
        def write(write: Write, notes: Vector[Write.Note], restart: Page.Restart): Either[Problems, Write.Written] =
          Left(NonEmptyVector.one(Write.Problem.NotReadBack(write.edits.head.key)))
      ,
      Reloader.unchanged(Reload.Generation(0L), state.header.file),
      state.header.restart match
        case Page.Restart.Restartable =>
          new Restarter:
            def restartable: Page.Restart = Page.Restart.Restartable
            def restart(): Either[Problems, Restarter.Asked] = Right(Restarter.Asked.Restarting)
        case Page.Restart.Manual => Restarter.manual
    )
