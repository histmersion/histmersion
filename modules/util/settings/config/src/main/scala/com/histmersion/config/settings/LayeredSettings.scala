package com.histmersion
package config.settings

import domain.kernel.problem.Problems
import kernel.boundary.config.NewtypeConfig.given
import util.nonempty.NonEmptyVector
import util.settings.{Catalogue, Page, Setting, SettingsFile, SettingsSource, Write}

import hearth.kindlings.sconfigderivation.ConfigWriter

import java.util.concurrent.atomic.AtomicReference
import java.util.concurrent.locks.ReentrantLock

import scala.annotation.tailrec

final class LayeredSettings(initial: Layers, base: Catalogue, stored: SettingsFile, plugins: Catalogue.Plugins)
    extends SettingsSource:
  private val current = AtomicReference(initial)

  def catalogue: Catalogue = base.including(plugins.declared)
  private val writing = ReentrantLock()

  def file: Page.File = current.get.file
  def setup: Page.Setup = current.get.setup
  def readings: Either[Problems, Vector[Setting.Reading]] = Right(current.get.readings(catalogue))

  def reread(): Either[Problems, Layers] =
    writing.lock()
    try
      for
        text <- stored.read
        included <- LayeredSettings.included(text, stored)
        next <- current.get.reread(text, included).left.map(NonEmptyVector.one)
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
          .map(expected => NonEmptyVector.one(Write.Problem.Changed(expected = expected, found = found)))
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
  def apply(initial: Layers, catalogue: Catalogue, stored: SettingsFile): LayeredSettings =
    new LayeredSettings(initial, catalogue, stored, Catalogue.Plugins.none)

  def apply(initial: Layers, catalogue: Catalogue, stored: SettingsFile, plugins: Catalogue.Plugins): LayeredSettings =
    new LayeredSettings(initial, catalogue, stored, plugins)

  def included(
      written: Option[Page.File.Text],
      stored: SettingsFile.Reading
  ): Either[Problems, Map[Setting.Lock.File, Page.File.Text]] =
    @tailrec def gathered(
        pending: List[Setting.Lock.File],
        seen: Set[Setting.Lock.File],
        found: Map[Setting.Lock.File, Page.File.Text]
    ): Either[Problems, Map[Setting.Lock.File, Page.File.Text]] = pending match
      case Nil                                 => Right(found)
      case file :: rest if seen.contains(file) => gathered(rest, seen, found)
      case file :: rest                        =>
        stored.included(file) match
          case Left(problems)    => Left(problems)
          case Right(None)       => gathered(rest, seen + file, found)
          case Right(Some(text)) =>
            Layers.includes(text) match
              case Left(problem) => Left(NonEmptyVector.one(problem))
              case Right(names)  => gathered(rest ++ names, seen + file, found + (file -> text))
    written.fold(Right(Vector.empty))(Layers.includes(_).left.map(NonEmptyVector.one)) match
      case Left(problems) => Left(problems)
      case Right(names)   => gathered(names.toList, Set.empty, Map.empty)

  private def raw(text: Page.File.Text): String = ConfigWriter[Page.File.Text].to(text).unwrapped.toString
