package com.histmersion.domain.library.sources

import com.histmersion.domain.kernel.database.{ReadTx, Transactor}
import com.histmersion.domain.kernel.problem.Problems
import com.histmersion.domain.library.{Citekey, LibraryState}
import com.histmersion.util.nonempty.NonEmptyVector
import java.util.concurrent.atomic.AtomicReference

trait SourceService:
  def get(citekey: Citekey): Either[Problems, Source]
  def body(citekey: Citekey): Either[Problems, Body]

object SourceService:
  def apply(transactor: Transactor, repository: Source.Repository): SourceService =
    Implementation(transactor = transactor, repository = repository)

  private def missing(citekey: Citekey): Problems = NonEmptyVector.one(Source.Problem.Missing(citekey))

  final private class Implementation(transactor: Transactor, repository: Source.Repository) extends SourceService:
    def get(citekey: Citekey): Either[Problems, Source] =
      transactor.read(found(citekey))

    def body(citekey: Citekey): Either[Problems, Body] =
      transactor.read(found(citekey).flatMap(source => repository.body(source.citekey)))

    private def found(citekey: Citekey)(using ReadTx): Either[Problems, Source] =
      repository
        .find(citekey)
        .flatMap {
          case Some(found) => Right(Some(found))
          case None        =>
            repository.renamed(citekey).flatMap(_.fold(Right(None))(current => repository.find(current)))
        }
        .flatMap(_.toRight(missing(citekey)))

  final class InMemory(state: AtomicReference[LibraryState]) extends SourceService:
    def get(citekey: Citekey): Either[Problems, Source] =
      found(state.get(), citekey)

    def body(citekey: Citekey): Either[Problems, Body] =
      val library = state.get()
      found(library, citekey).map(source => library.bodies.getOrElse(source.citekey, Body.empty))

    private def found(library: LibraryState, citekey: Citekey): Either[Problems, Source] =
      library.sources
        .get(citekey)
        .orElse(library.renamed.get(citekey).flatMap(library.sources.get))
        .toRight(missing(citekey))
