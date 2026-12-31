package com.histmersion
package server

import domain.kernel.creator.Creator
import domain.kernel.grant.Granted
import domain.kernel.problem.Problems
import domain.library.citations.Edge
import domain.library.notes.{NoteFiles, NoteImportService}
import domain.library.sources.{Import, SourceService}
import kernel.Newtype
import util.storage.{Files, Key}

import io.github.iltotore.iron.constraint.any.Pure

import java.util.Arrays

final class NoteSeed(files: Files^, reader: NoteFiles^, notes: NoteImportService, sources: SourceService):
  def run(directory: Key, overwrite: NoteFiles.Overwrite, creator: Creator)(using
      Granted.LibraryWrite,
      Granted.MediaWrite
  ): Either[Problems, NoteSeed.Report] =
    for
      entries <- files.list(directory)
      selected = entries.filter(key => files.plain(key) && NoteSeed.Text.markdown(key))
      outcomes = selected.sortWith(NoteSeed.Text.before).map { key =>
        NoteSeed.Result(key, reader.read(key, overwrite).flatMap(notes.publish(_, creator)))
      }
      resolved <- sources.resolve(creator)
    yield NoteSeed.Report(outcomes, resolved)

object NoteSeed:
  final case class Result(note: Key, outcome: Either[Problems, Import.Done])
  final case class Report(notes: Vector[Result], resolved: Edge.Count)

  private object Text extends Newtype[String, Pure]:
    def markdown(key: Key): Boolean = unwrap(lift.carried(key.name)).endsWith(".md")
    def before(left: Key, right: Key): Boolean =
      Arrays.compare(
        unwrap(lift.carried(left)).codePoints().toArray,
        unwrap(lift.carried(right)).codePoints().toArray
      ) < 0
