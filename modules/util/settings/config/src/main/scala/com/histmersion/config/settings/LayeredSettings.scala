package com.histmersion.config.settings

import com.histmersion.domain.kernel.problem.Problems
import com.histmersion.kernel.boundary.config.NewtypeConfig.given
import com.histmersion.util.nonempty.NonEmptyVector
import com.histmersion.util.settings.{Catalogue, Page, Setting, SettingsFile, SettingsSource, Write}
import hearth.kindlings.sconfigderivation.ConfigWriter
import java.util.concurrent.atomic.AtomicReference
import java.util.concurrent.locks.ReentrantLock

final class LayeredSettings(initial: Layers, val catalogue: Catalogue, stored: SettingsFile) extends SettingsSource:
  private val current = AtomicReference(initial)
  private val writing = ReentrantLock()

  def file: Page.File = current.get.file
  def setup: Page.Setup = current.get.setup
  def readings: Either[Problems, Vector[Setting.Reading]] = Right(current.get.readings(catalogue))

  def reread(): Either[Problems, Layers] =
    writing.lock()
    try
      for
        text <- stored.read
        next <- current.get.reread(text).left.map(NonEmptyVector.one)
      yield
        current.set(next)
        next
    finally writing.unlock()

  def write(write: Write, notes: Vector[Write.Note], restart: Page.Restart): Either[Problems, Write.Written] =
    writing.lock()
    try
      for
        text <- stored.read
        found = text.fold(Page.File.Version.missing)(_.version)
        _ <- write.expected
          .filter(_ != found)
          .map(expected => NonEmptyVector.one(Write.Problem.Changed(expected, found)))
          .toLeft(())
        edited <- SettingsText.edited(text.fold(SettingsText.header)(LayeredSettings.raw), write.lastOfEach, catalogue)
        written <-
          if edited.changed.isEmpty then
            Right(written(current.get, edited, None, Write.Created.Updated, notes, restart))
          else
            for
              next <- current.get.withUserText(edited.text).left.map(NonEmptyVector.one)
              _ <- edited.readBack(next)
              backup <- stored.replace(ReferenceConf.read[Page.File.Text](edited.text))
            yield
              current.set(next)
              val created = if text.isEmpty then Write.Created.Created else Write.Created.Updated
              written(next, edited, backup, created, notes, restart)
      yield written
    finally writing.unlock()

  private def written(
      layers: Layers,
      edited: SettingsText,
      backup: Option[Write.Backup],
      created: Write.Created,
      notes: Vector[Write.Note],
      restart: Page.Restart
  ): Write.Written =
    Write.Written(
      file = layers.file,
      changed = edited.changed,
      unchanged = edited.unchanged,
      backup = backup,
      created = created,
      restarts = Write.restarts(catalogue, edited.changed),
      notes = notes ++ edited.changed.flatMap(key => layers.shadowing(key, catalogue).map(Write.Note.Shadowed(key, _))),
      restart = restart
    )

object LayeredSettings:
  private def raw(text: Page.File.Text): String = ConfigWriter[Page.File.Text].to(text).unwrapped.toString
