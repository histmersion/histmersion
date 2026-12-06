package com.histmersion.domain.library.sources

import com.histmersion.domain.kernel.database.{ReadTx, Transactor}
import com.histmersion.domain.kernel.problem.Problems
import com.histmersion.domain.library.{Citekey, LibraryState}
import com.histmersion.util.nonempty.NonEmptyVector
import java.time.Clock
import java.util.concurrent.atomic.AtomicReference

trait SourceService:
  def get(citekey: Citekey): Either[Problems, Source]
  def current(citekey: Citekey): Either[Problems, Option[Citekey]]
  def body(citekey: Citekey): Either[Problems, Body]
  def passages(citekey: Citekey, asked: Passages.Asked): Either[Problems, Passages]
  def citekeys: Either[Problems, Vector[Citekey]]
  def aliases: Either[Problems, Vector[Source.Alias]]

object SourceService:
  final case class Site(clock: Clock, passages: Passages.Limits)

  def apply(transactor: Transactor, repository: Source.Repository, site: Site): SourceService =
    Implementation(transactor = transactor, repository = repository, site = site)

  private def missing(citekey: Citekey): Problems = NonEmptyVector.one(Source.Problem.Missing(citekey))

  final private class Implementation(transactor: Transactor, repository: Source.Repository, site: Site)
      extends SourceService:
    def get(citekey: Citekey): Either[Problems, Source] =
      transactor.read(found(citekey))

    def current(citekey: Citekey): Either[Problems, Option[Citekey]] =
      transactor.read(located(citekey).map(_.map(_.citekey)))

    def body(citekey: Citekey): Either[Problems, Body] =
      transactor.read(found(citekey).flatMap(source => repository.body(source.citekey)))

    def passages(citekey: Citekey, asked: Passages.Asked): Either[Problems, Passages] =
      transactor
        .read(found(citekey).flatMap(source => repository.body(source.citekey).map(source.citekey -> _)))
        .flatMap((current, body) =>
          Passages.found(citekey = current, body = body, asked = asked, limits = site.passages, clock = site.clock)
        )

    def citekeys: Either[Problems, Vector[Citekey]] =
      transactor.read(repository.citekeys)

    def aliases: Either[Problems, Vector[Source.Alias]] =
      transactor.read(repository.aliases)

    private def found(citekey: Citekey)(using ReadTx): Either[Problems, Source] =
      located(citekey).flatMap(_.toRight(missing(citekey)))

    private def located(citekey: Citekey)(using ReadTx): Either[Problems, Option[Source]] =
      repository
        .find(citekey)
        .flatMap {
          case Some(found) => Right(Some(found))
          case None        =>
            repository.renamed(citekey).flatMap(_.fold(Right(None))(current => repository.find(current)))
        }

  final class InMemory(state: AtomicReference[LibraryState], site: Site) extends SourceService:
    def get(citekey: Citekey): Either[Problems, Source] =
      found(state.get(), citekey)

    def current(citekey: Citekey): Either[Problems, Option[Citekey]] =
      Right(located(state.get(), citekey).map(_.citekey))

    def body(citekey: Citekey): Either[Problems, Body] =
      val library = state.get()
      found(library, citekey).map(source => bodyOf(library, source.citekey))

    def passages(citekey: Citekey, asked: Passages.Asked): Either[Problems, Passages] =
      val library = state.get()
      found(library, citekey).flatMap(source =>
        Passages.found(
          citekey = source.citekey,
          body = bodyOf(library, source.citekey),
          asked = asked,
          limits = site.passages,
          clock = site.clock
        )
      )

    def citekeys: Either[Problems, Vector[Citekey]] =
      Right(state.get().sources.keys.toVector.sorted)

    def aliases: Either[Problems, Vector[Source.Alias]] =
      Right(
        state
          .get()
          .renamed
          .toVector
          .sortBy(_._1)
          .map((former, current) => Source.Alias(former = former, current = current))
      )

    private def bodyOf(library: LibraryState, citekey: Citekey): Body =
      library.bodies.getOrElse(citekey, Body.empty)

    private def found(library: LibraryState, citekey: Citekey): Either[Problems, Source] =
      located(library, citekey).toRight(missing(citekey))

    private def located(library: LibraryState, citekey: Citekey): Option[Source] =
      library.sources.get(citekey).orElse(library.renamed.get(citekey).flatMap(library.sources.get))
