package com.histmersion
package util.settings

import domain.kernel.grant.Granted
import domain.kernel.problem.Problems
import util.database.SharedState
import util.nonempty.NonEmptyVector

import scala.annotation.tailrec
import scala.caps.SharedCapability

trait SettingsService extends SharedCapability:
  def page(within: Option[Setting.Key])(using Granted.SettingsRead): Either[Problems, Page]
  def write(write: Write)(using Granted.SettingsWrite): Either[Problems, Write.Written]
  def reload()(using Granted.SettingsWrite): Reload.Report
  def restart()(using Granted.SettingsWrite): Either[Problems, Restarter.Asked]

object SettingsService:
  def apply(source: SettingsSource, reloader: Reloader^, restarter: Restarter): SettingsService =
    Implementation(source = source, reloader = reloader, restarter = restarter)

  final case class State(header: Page.Header, catalogue: Catalogue, readings: Vector[Setting.Reading]) derives CanEqual

  final private class Implementation(source: SettingsSource, reloader: Reloader^, restarter: Restarter)
      extends SettingsService:
    def page(within: Option[Setting.Key])(using Granted.SettingsRead): Either[Problems, Page] =
      source.readings.map(readings =>
        Page.of(Page.Header(source.file, source.setup, restarter.restartable), source.catalogue, readings, within)
      )

    def write(write: Write)(using Granted.SettingsWrite): Either[Problems, Write.Written] =
      for
        notes <- write.checked(source.catalogue)
        readings <- source.readings
        _ <- write.unlocked(readings)
        written <- source.write(write, notes, restarter.restartable)
      yield written

    def reload()(using Granted.SettingsWrite): Reload.Report = reloader.reload()

    def restart()(using Granted.SettingsWrite): Either[Problems, Restarter.Asked] = restarter.restart()

  final class InMemory(state: SharedState[State]) extends SettingsService:
    def page(within: Option[Setting.Key])(using Granted.SettingsRead): Either[Problems, Page] = {
      val current = state.get()
      Right(Page.of(current.header, current.catalogue, current.readings, within))
    }

    def reload()(using Granted.SettingsWrite): Reload.Report =
      Reloader.unchanged(Reload.Generation(0L), state.get().header.file).reload()

    def restart()(using Granted.SettingsWrite): Either[Problems, Restarter.Asked] =
      state.get().header.restart match
        case Page.Restart.Restartable => Right(Restarter.Asked.Restarting)
        case Page.Restart.Manual      => Restarter.manual.restart()

    def write(write: Write)(using Granted.SettingsWrite): Either[Problems, Write.Written] =
      state.joined {
        @tailrec def attempt(): Either[Problems, Write.Written] =
          val current = state.get()
          InMemory.written(current, write) match
            case Left(problems)         => Left(problems)
            case Right((next, written)) =>
              if state.compareAndSet(before = current, after = next) then Right(written) else attempt()
        attempt()
      }

  object InMemory:
    private def written(current: State, write: Write): Either[Problems, (State, Write.Written)] =
      val file = current.header.file
      for
        notes <- write.checked(current.catalogue)
        _ <- write.unlocked(current.readings)
        _ <- write.expected
          .filter(_ != file.version)
          .map(expected => NonEmptyVector.one(Write.Problem.Changed(expected = expected, found = file.version)))
          .toLeft(())
      yield
        val edits = write.lastOfEach
        val changed = edits.filter(edit => current.readings.exists(reading => changes(reading, edit)))
        val unchanged = edits.filterNot(changed.contains).map(_.key)
        val readings = current.readings.map(reading =>
          changed.find(_.key == reading.setting.key).fold(reading)(edit => edited(reading, edit))
        )
        val written = Page.File(
          path = file.path,
          presence = Page.File.Presence.Exists,
          version = if changed.isEmpty then file.version else Page.File.Text.lift.carried(file.version).version,
          unknown = file.unknown
        )
        val header = Page.Header(
          written,
          if changed.isEmpty then current.header.setup else Page.Setup.Done,
          current.header.restart
        )
        val shadowed = changed.flatMap(edit =>
          readings
            .find(reading => reading.setting.key == edit.key && reading.source == Setting.Source.Environment)
            .flatMap(reading => reading.setting.variable.map(Write.Note.Shadowed(edit.key, _)))
        )
        (
          State(header, current.catalogue, readings),
          Write.Written(
            file = written,
            changed = changed.map(_.key),
            unchanged = unchanged,
            backup = None,
            created =
              if file.presence == Page.File.Presence.Missing && changed.nonEmpty then Write.Created.Created
              else Write.Created.Updated,
            restarts = Write.restarts(current.catalogue, changed.map(_.key)),
            notes = notes ++ shadowed,
            restart = current.header.restart
          )
        )

    private def changes(reading: Setting.Reading, edit: Write.Edit): Boolean =
      reading.setting.key == edit.key && (edit match
        case Write.Edit.Set(_, value) => !reading.inFile.contains(Setting.Value.lift.carried(value))
        case Write.Edit.Unset(_)      => reading.inFile.isDefined)

    private def edited(reading: Setting.Reading, edit: Write.Edit): Setting.Reading =
      val environment = reading.source == Setting.Source.Environment
      edit match
        case Write.Edit.Set(_, typed) =>
          val value = Setting.Value.lift.carried(typed)
          Setting.Reading(
            reading.setting,
            inFile = Some(value),
            effective = if environment then reading.effective else Some(value),
            source = if environment then Setting.Source.Environment else Setting.Source.File,
            credential = reading.credential,
            lock = reading.lock
          )
        case Write.Edit.Unset(_) =>
          Setting.Reading(
            reading.setting,
            inFile = None,
            effective = if environment then reading.effective else reading.setting.default,
            source = if environment then Setting.Source.Environment else Setting.Source.Default,
            credential = reading.credential,
            lock = reading.lock
          )
