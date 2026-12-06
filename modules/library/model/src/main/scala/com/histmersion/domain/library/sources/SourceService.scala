package com.histmersion.domain.library.sources

import com.histmersion.domain.kernel.creator.Creator
import com.histmersion.domain.kernel.database.{ReadTx, Transactor}
import com.histmersion.domain.kernel.entity.{Id, IdSource}
import com.histmersion.domain.kernel.grant.Granted
import com.histmersion.domain.kernel.paging.Paging
import com.histmersion.domain.kernel.problem.Problems
import com.histmersion.domain.library.{Citekey, LibraryState}
import com.histmersion.kernel.Words
import com.histmersion.util.identity.{Origin, Record}
import hearth.kindlings.optics.syntax.*
import com.histmersion.util.nonempty.NonEmptyVector
import java.time.Clock
import java.util.concurrent.atomic.AtomicReference

trait SourceService:
  def get(citekey: Citekey): Either[Problems, Source]
  def current(citekey: Citekey): Either[Problems, Option[Citekey]]
  def body(citekey: Citekey): Either[Problems, Body]
  def scan(citekey: Citekey): Either[Problems, Option[Body.Text]]
  def read(citekey: Citekey, asked: Body.Asked): Either[Problems, Body.Slice]
  def mentions(citekey: Citekey): Either[Problems, Vector[ArticleMentions.Mention]]
  def passages(citekey: Citekey, asked: Passages.Asked): Either[Problems, Passages]
  def citekeys: Either[Problems, Vector[Citekey]]
  def aliases: Either[Problems, Vector[Source.Alias]]
  def linked(names: Set[Citekey]): Either[Problems, Map[Citekey, Citekey]]
  def unread(read: Source.Read, page: Paging): Either[Problems, Paging.Paged[Source]]
  def known(citekeys: Set[Citekey], uids: Set[Id[Record]]): Either[Problems, Source.Known]
  def put(citekey: Citekey, put: Put, creator: Creator)(using Granted.LibraryWrite): Either[Problems, Source]
  def patch(citekey: Citekey, patch: Patch)(using Granted.LibraryWrite): Either[Problems, Source]

object SourceService:
  final case class Site(
      clock: Clock,
      passages: Passages.Limits,
      fullText: Body.Length,
      mentions: ArticleMentions,
      ids: IdSource,
      origin: Id[Origin]
  ):
    def made(creator: Creator): Put.Made =
      Put.Made(
        uid = ids.next[Record](),
        origin = origin,
        creator = creator,
        added = Source.Added.of(clock),
        at = Source.Time.of(clock)
      )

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

    def scan(citekey: Citekey): Either[Problems, Option[Body.Text]] =
      transactor.read(found(citekey).flatMap(source => repository.scan(source.citekey)))

    def read(citekey: Citekey, asked: Body.Asked): Either[Problems, Body.Slice] =
      body(citekey).map(_.read(asked, site.fullText))

    def mentions(citekey: Citekey): Either[Problems, Vector[ArticleMentions.Mention]] =
      transactor.read(found(citekey)).flatMap(source => site.mentions.of(source.citekey))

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

    def linked(names: Set[Citekey]): Either[Problems, Map[Citekey, Citekey]] =
      if names.isEmpty then Right(Map.empty) else transactor.read(repository.linked(names)).map(Source.Link.chosen)

    def unread(read: Source.Read, page: Paging): Either[Problems, Paging.Paged[Source]] =
      transactor.read(repository.unread(read, page))

    def known(citekeys: Set[Citekey], uids: Set[Id[Record]]): Either[Problems, Source.Known] =
      if citekeys.isEmpty && uids.isEmpty then Right(Source.Known(Vector.empty, Map.empty))
      else transactor.read(repository.known(citekeys, uids))

    def put(citekey: Citekey, put: Put, creator: Creator)(using Granted.LibraryWrite): Either[Problems, Source] =
      val made = site.made(creator)
      transactor.write(
        located(citekey).flatMap {
          case Some(current) => repository.rewrite(put.over(current, made.at), current.updated)
          case None          => repository.insert(put.fresh(citekey, made))
        }
      )

    def patch(citekey: Citekey, patch: Patch)(using Granted.LibraryWrite): Either[Problems, Source] =
      val at = Source.Time.of(site.clock)
      transactor.write(
        for
          current <- found(citekey)
          outgoing <- repository.outgoing(current.citekey)
          patched <- patch.applied(current, outgoing, at)
          written <- repository.rewrite(patched, current.updated)
        yield written
      )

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

    def scan(citekey: Citekey): Either[Problems, Option[Body.Text]] =
      val library = state.get()
      found(library, citekey).map(source => library.scans.get(source.citekey))

    def read(citekey: Citekey, asked: Body.Asked): Either[Problems, Body.Slice] =
      body(citekey).map(_.read(asked, site.fullText))

    def mentions(citekey: Citekey): Either[Problems, Vector[ArticleMentions.Mention]] =
      found(state.get(), citekey).flatMap(source => site.mentions.of(source.citekey))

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

    def linked(names: Set[Citekey]): Either[Problems, Map[Citekey, Citekey]] =
      val library = state.get()
      val links = names.toVector.flatMap { name =>
        library.sources.keys.toVector.collect {
          case citekey if citekey == name =>
            Source.Link(name = name, citekey = citekey, rank = Source.Link.Rank.Exact)
          case citekey if citekey.continues(name) =>
            Source.Link(name = name, citekey = citekey, rank = Source.Link.Rank.Prefix)
        } ++ library.renamed
          .get(name)
          .map(current => Source.Link(name = name, citekey = current, rank = Source.Link.Rank.Former))
      }
      Right(Source.Link.chosen(links))

    def aliases: Either[Problems, Vector[Source.Alias]] =
      Right(
        state
          .get()
          .renamed
          .toVector
          .sortBy(_._1)
          .map((former, current) => Source.Alias(former = former, current = current))
      )

    def unread(read: Source.Read, page: Paging): Either[Problems, Paging.Paged[Source]] =
      Right(
        page.of(
          state
            .get()
            .sources
            .values
            .toVector
            .filterNot(source => read.citekeys.contains(source.citekey) || read.uids.contains(source.uid))
            .sorted(using byTitle)
        )
      )

    def known(citekeys: Set[Citekey], uids: Set[Id[Record]]): Either[Problems, Source.Known] =
      val library = state.get()
      val renamed = library.renamed.filter((former, _) => citekeys.contains(former))
      val wanted = citekeys ++ renamed.values
      Right(
        Source.Known(
          sources = library.sources.values.toVector
            .filter(source => wanted.contains(source.citekey) || uids.contains(source.uid))
            .sortBy(_.citekey),
          renamed = renamed
        )
      )

    def put(citekey: Citekey, put: Put, creator: Creator)(using Granted.LibraryWrite): Either[Problems, Source] =
      val made = site.made(creator)
      val library = state.get()
      val written = located(library, citekey).fold(put.fresh(citekey, made))(current => put.over(current, made.at))
      Right(stored(written))

    def patch(citekey: Citekey, patch: Patch)(using Granted.LibraryWrite): Either[Problems, Source] =
      val library = state.get()
      for
        current <- found(library, citekey)
        outgoing = (library.edges.filter(_.from == current.citekey).map(_.kind) ++
          library.unresolved.filter(_.from == current.citekey).map(_.kind)).toSet
        patched <- patch.applied(current, outgoing, Source.Time.of(site.clock))
      yield stored(patched)

    private def stored(source: Source): Source =
      val _ = state.updateAndGet((library: LibraryState) =>
        library.modify(_.sources).using(_.updated(source.citekey, source))
      )
      source

    private def byTitle: Ordering[Source] =
      Ordering.by[Source, (Words.Text, Words.Text)](source => (Words.text(source.title), Words.text(source.citekey)))

    private def bodyOf(library: LibraryState, citekey: Citekey): Body =
      library.bodies.get(citekey).orElse(library.scans.get(citekey).map(Body.whole)).getOrElse(Body.empty)

    private def found(library: LibraryState, citekey: Citekey): Either[Problems, Source] =
      located(library, citekey).toRight(missing(citekey))

    private def located(library: LibraryState, citekey: Citekey): Option[Source] =
      library.sources.get(citekey).orElse(library.renamed.get(citekey).flatMap(library.sources.get))
