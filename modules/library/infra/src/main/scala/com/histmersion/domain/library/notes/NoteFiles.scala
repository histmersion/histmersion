package com.histmersion
package domain.library.notes

import domain.kernel.problem.{Outcome, Problem as KernelProblem, Problems}
import domain.library.Citekey
import domain.library.sources.{Body, Import, Source}
import domain.media.assets.{Bytes, Mime, Name, NewFigure}
import kernel.Newtype
import kernel.boundary.yaml.{Document, Yaml}
import util.nonempty.NonEmptyVector
import util.storage.{Content, Files, Key}

import io.github.iltotore.iron.constraint.any.Pure

import scala.caps.SharedCapability

final class NoteFiles(files: Files^, format: SourceNote.Format, measure: NewFigure.Measure, largest: Bytes.Limit)
    extends SharedCapability:
  import NoteFiles.*

  def read(note: Key, overwrite: Overwrite): Either[Problems, NoteImportService.Prepared] =
    for
      content <- files.read(note)
      text = Text.note(content)
      read <- format.read(text).toRight(NonEmptyVector.one(SourceNote.Problem.Unframed))
      front <- Document
        .note[SourceNote.Text, Source.Notes](text)
        .toRight(NonEmptyVector.one(SourceNote.Problem.Unframed))
      path <- front.front
        .get[Text](Yaml.Key("md_path"))
        .flatMap(_.nonblank)
        .fold[Either[Problems, Option[Key]]](Right(None))(_.path.map(Some(_)))
      body <- path
        .filter(files.plain)
        .fold[Either[Problems, Option[Body.Text]]](Right(None))(key =>
          files.read(key).map(content => Some(Text.body(content)))
        )
      stat <- files.stat(note)
      source <- read.imported(
        text,
        Some(Text.filename(note)),
        body,
        if overwrite == Overwrite.Replace then None else stat.map(value => Import.Edited.lift.carried(value.modified))
      )
      directory <- path.fold[Either[Problems, Key]](Text.directory(source.citekey)) { body =>
        Right(body.parent / Key("figures"))
      }
      figures <- figures(directory)
    yield NoteImportService.Prepared(source, figures)

  private def figures(directory: Key): Either[Problems, Vector[NewFigure]] =
    if !files.exists(directory) then Right(Vector.empty)
    else
      files.list(directory).map { entries =>
        val selected =
          entries.filter(key => files.plain(key) && Mime.imageType(Mime.ofName(Name.lift.carried(key.name))).nonEmpty)
        val prepared = selected.flatMap { key =>
          files
            .stat(key)
            .toOption
            .flatten
            .filter(stat => Size.admits(stat.size, largest))
            .flatMap { before =>
              files
                .readRange(key, Files.Offset(0L), before.size)
                .toOption
                .filter(_ => files.stat(key).toOption.contains(Some(before)))
            }
            .map(content => measure.file(Name.lift.carried(key.name), Bytes.from(content.toBytes.toVector)))
        }
        NewFigure.select(prepared, largest)
      }

object NoteFiles:
  enum Overwrite derives CanEqual:
    case Safe, Replace

  enum Problem extends KernelProblem derives CanEqual:
    case InvalidPath
    def outcome: Outcome = Outcome.Usage

  private type Text = Text.T
  private object Text extends Newtype[String, Pure]:
    def note(content: Content): SourceNote.Text = SourceNote.Text.lift.carried(carry(content.text))
    def body(content: Content): Body.Text = Body.Text.lift.carried(carry(content.text))
    def filename(key: Key): SourceNote.Read.Name =
      SourceNote.Read.Name.lift.carried(carry(unwrap(lift.carried(key.name)).stripSuffix(".md")))
    def directory(key: Citekey): Either[Problems, Key] =
      Key.lift
        .parsed(lift.carried(key))
        .left
        .map(_ => NonEmptyVector.one(Problem.InvalidPath))
        .map(name => Key("md") / name / Key("figures"))
    extension (text: Text)
      def nonblank: Option[Text] = Option.when(unwrap(text).trim.nonEmpty)(carry(unwrap(text).trim))
      def path: Either[Problems, Key] =
        Key.lift.parsed(text).left.map(_ => NonEmptyVector.one(Problem.InvalidPath))

  private object Size extends Newtype[Long, Pure]:
    def admits(size: Files.Count, limit: Bytes.Limit): Boolean =
      val length = unwrap(lift.carried(size))
      length > 0L && length <= unwrap(lift.carried(limit))
