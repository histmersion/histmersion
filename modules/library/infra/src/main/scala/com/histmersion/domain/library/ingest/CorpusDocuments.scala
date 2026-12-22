package com.histmersion
package domain.library.ingest

import domain.kernel.problem.Problems
import util.nonempty.NonEmptyVector
import util.storage.{Files, Location, Root, StorageProblem}

final class CorpusDocuments(corpus: Option[Root], limit: Upload.Size) extends Ingest.Corpus:
  def read(path: Ingest.Corpus.Path): Either[Problems, Upload] =
    for
      root <- corpus.toRight(NonEmptyVector.one(Ingest.Problem.NoCorpus))
      key <- root.confined(Root.lift.carried(path)).toRight(NonEmptyVector.one(Ingest.Problem.OutsideCorpus))
      files <- Files.existing(Location.CorpusFolder, root)
      stat <- files.stat(key)
      found <- stat.toRight(NonEmptyVector.one(StorageProblem.Missing(Location.CorpusFolder, key)))
      size = Upload.Size.lift.carried(found.size)
      _ <- Either.cond(
        !size.exceeds(limit),
        (),
        NonEmptyVector.one(Ingest.Problem.TooLarge(size = size, limit = limit))
      )
      content <- files.read(key)
    yield Upload(Upload.Name.lift.carried(key.name), Upload.Bytes.copied(content.toBytes))
