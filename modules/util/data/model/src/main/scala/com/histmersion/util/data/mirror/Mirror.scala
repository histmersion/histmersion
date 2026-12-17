package com.histmersion
package util.data.mirror

import domain.kernel.grant.Granted
import domain.kernel.problem.Problems
import kernel.Newtype
import util.nonempty.NonEmptyVector
import util.storage.Key

import io.github.iltotore.iron.constraint.any.Pure

trait Mirror:
  def index(only: Vector[Export.Record])(using Granted.SettingsRead): Either[Problems, Mirror.Index]
  def note(name: Export.Name, record: Export.Record)(using Granted.SettingsRead): Either[Problems, Mirror.Text]

object Mirror:
  def apply(exports: Vector[Export], notes: Vector[Notes]): Mirror = Traversal(exports, notes)

  trait Notes:
    def name: Export.Name
    def listed: Either[Problems, Vector[Export.Listed]]
    def retired: Either[Problems, Vector[Export.Record]]
    def note(record: Export.Record): Either[Problems, Text]

  type Text = Text.T
  object Text extends Newtype[String, Pure]

  final case class File(name: Export.Name, record: Export.Record, path: Key) derives CanEqual

  final case class Index(files: Vector[File], prune: Vector[Key]) derives CanEqual

  object Index:
    val empty: Index = Index(Vector.empty, Vector.empty)

  final private class Traversal(exports: Vector[Export], notes: Vector[Notes]) extends Mirror:
    def index(only: Vector[Export.Record])(using Granted.SettingsRead): Either[Problems, Index] =
      exports.foldLeft[Either[Problems, Index]](Right(Index.empty)) { (before, registered) =>
        for
          index <- before
          listed <- owned(registered.name)(_.listed)
          selected = if only.isEmpty then listed else listed.filter(entry => only.contains(entry.record))
          files <- each(selected)(entry => registered.file(entry).map(File(registered.name, entry.record, _)))
          retired <- if only.isEmpty then owned(registered.name)(_.retired) else Right(Vector.empty)
          placed <- each(retired)(registered.retired)
          written = (index.files ++ files).map(_.path).toSet
        yield Index(
          index.files ++ files,
          index.prune ++ placed.flatten.filterNot(written).filterNot(index.prune.contains).distinct
        )
      }

    def note(name: Export.Name, record: Export.Record)(using Granted.SettingsRead): Either[Problems, Text] =
      owned(name)(_.note(record))

    private def owned[A](name: Export.Name)(use: Notes => Either[Problems, A]): Either[Problems, A] =
      val registered = exports.exists(_.name == name)
      notes
        .filter(port => registered && port.name == name)
        .foldLeft[Option[Either[Problems, A]]](None)((found, port) => found.orElse(Some(use(port))))
        .getOrElse(Left(NonEmptyVector.one(Export.Problem.Unregistered(name))))

    private def each[A, B](values: Vector[A])(step: A => Either[Problems, B]): Either[Problems, Vector[B]] =
      values.foldLeft[Either[Problems, Vector[B]]](Right(Vector.empty))((before, value) =>
        before.flatMap(done => step(value).map(done :+ _))
      )
