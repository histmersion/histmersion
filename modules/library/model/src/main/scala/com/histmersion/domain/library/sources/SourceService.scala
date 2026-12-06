package com.histmersion.domain.library.sources

import com.histmersion.domain.kernel.creator.Creator
import com.histmersion.domain.kernel.database.{ReadTx, Transactor, WriteTx}
import com.histmersion.domain.kernel.entity.{Id, IdSource}
import com.histmersion.domain.kernel.grant.Granted
import com.histmersion.domain.kernel.paging.Paging
import com.histmersion.domain.kernel.problem.Problems
import com.histmersion.domain.library.{Citekey, LibraryState}
import com.histmersion.domain.library.citations.Edge
import com.histmersion.domain.library.findings.Finding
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
  def findings(citekey: Citekey): Either[Problems, Vector[Finding]]
  def read(citekey: Citekey, asked: Body.Asked): Either[Problems, Body.Slice]
  def mentions(citekey: Citekey): Either[Problems, Vector[ArticleMentions.Mention]]
  def passages(citekey: Citekey, asked: Passages.Asked): Either[Problems, Passages]
  def citekeys: Either[Problems, Vector[Citekey]]
  def aliases: Either[Problems, Vector[Source.Alias]]
  def linked(names: Set[Citekey]): Either[Problems, Map[Citekey, Citekey]]
  def unread(read: Source.Read, page: Paging): Either[Problems, Paging.Paged[Source]]
  def known(citekeys: Set[Citekey], uids: Set[Id[Record]]): Either[Problems, Source.Known]
  def put(citekey: Citekey, put: Put, creator: Creator)(using Granted.LibraryWrite): Either[Problems, Source]
  def patch(citekey: Citekey, patch: Patch, creator: Creator)(using Granted.LibraryWrite): Either[Problems, Source]
  def edges(citekey: Citekey): Either[Problems, Edge.Wired]
  def resolve(creator: Creator)(using Granted.LibraryWrite): Either[Problems, Edge.Count]

object SourceService:
  final case class Site(
      clock: Clock,
      passages: Passages.Limits,
      fullText: Body.Length,
      chunk: Body.Length,
      mentions: ArticleMentions,
      ids: IdSource,
      origin: Id[Origin]
  ):
    def cut(scan: Option[Body.Text]): Body = scan.fold(Body.empty)(Body.cut(_, chunk))

    def settled(
        citekey: Citekey,
        replaced: Finding.Replaced,
        stored: Vector[Finding],
        creator: Creator
    ): Vector[Finding] =
      val made = Finding.Made(creator = creator, at = Finding.Time.lift.carried(Source.Time.of(clock)), origin = origin)
      replaced.settled(citekey, stored, made, replaced.unstored(stored).map(_ => ids.next[Record]()))

    def wired(
        from: Citekey,
        outgoing: Vector[Edge.Outgoing],
        links: Vector[Source.Link],
        creator: Creator,
        at: Source.Time
    ): Edge.Wired =
      Edge.Wired.settled(
        from = from,
        outgoing = outgoing,
        known = Source.Link.canonical(links),
        creator = creator,
        at = Edge.Time.lift.carried(at)
      )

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

    def findings(citekey: Citekey): Either[Problems, Vector[Finding]] =
      transactor.read(found(citekey).flatMap(source => repository.findings(source.citekey)))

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
        for
          current <- located(citekey)
          key = current.fold(citekey)(_.citekey)
          formers <- repository.formers(key)
          outgoing <- put.outgoing(key, formers)
          written <- current match
            case Some(stored) => repository.rewrite(put.over(stored, made.at), stored.updated)
            case None         => repository.insert(put.fresh(citekey, made))
          _ <- repository.rescan(written.citekey, put.body, site.cut(put.body))
          _ <- refound(written.citekey, Finding.Replaced.all(written.citekey, put.findings), creator)
          _ <- rewired(written, outgoing, creator)
        yield written
      )

    def patch(citekey: Citekey, patch: Patch, creator: Creator)(using
        Granted.LibraryWrite
    ): Either[Problems, Source] =
      val at = Source.Time.of(site.clock)
      transactor.write(
        for
          current <- found(citekey)
          stored <- repository.wired(current.citekey)
          patched <- patch.written(current, stored.outgoing, citekey, at)
          written <- repository.rewrite(patched.source, current.updated)
          _ <- patch.body.fold[Either[Problems, Unit]](Right(()))(scan =>
            repository.rescan(written.citekey, Some(scan), site.cut(Some(scan)))
          )
          _ <- patch.findings.fold[Either[Problems, Unit]](Right(()))(asked =>
            repository
              .findings(written.citekey)
              .flatMap(stored => refound(written.citekey, asked.applied(written.citekey, stored), creator))
          )
          _ <- rewired(written, patched.outgoing, creator)
        yield written
      )

    def edges(citekey: Citekey): Either[Problems, Edge.Wired] =
      transactor.read(found(citekey).flatMap(source => repository.wired(source.citekey)))

    def resolve(creator: Creator)(using Granted.LibraryWrite): Either[Problems, Edge.Count] =
      val at = Source.Time.of(site.clock)
      transactor.write(
        for
          parked <- repository.parked
          targets = parked.flatMap(_.to.target).toSet
          links <- if targets.isEmpty then Right(Vector.empty) else repository.linked(targets)
          moved = Edge.Unresolved.moved(parked, Source.Link.chosen(links), creator, Edge.Time.lift.carried(at))
          _ <- repository.resolve(moved, at)
        yield Edge.Count.of(moved)
      )

    private def rewired(written: Source, outgoing: Vector[Edge.Outgoing], creator: Creator)(using
        WriteTx
    ): Either[Problems, Unit] =
      val names = outgoing.flatMap(_.to.citekey).toSet
      for
        links <- if names.isEmpty then Right(Vector.empty) else repository.linked(names)
        wired = site.wired(written.citekey, outgoing, links, creator, written.updated)
        _ <- repository.rewire(written.citekey, wired, written.updated)
        _ <- repository.promote(written.citekey, written.updated)
      yield ()

    private def refound(citekey: Citekey, replaced: Finding.Replaced, creator: Creator)(using
        WriteTx
    ): Either[Problems, Unit] =
      repository
        .findings(citekey)
        .flatMap(stored => repository.refind(citekey, site.settled(citekey, replaced, stored, creator)))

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

    def findings(citekey: Citekey): Either[Problems, Vector[Finding]] =
      val library = state.get()
      found(library, citekey).map(source => findingsOf(library, source.citekey).sortBy(_.id))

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
      Right(Source.Link.chosen(links(state.get(), names)))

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
      val current = located(library, citekey)
      val key = current.fold(citekey)(_.citekey)
      put
        .outgoing(key, library.renamed.collect { case (former, now) if now == key => former }.toSet)
        .map { outgoing =>
          val written = current.fold(put.fresh(citekey, made))(existing => put.over(existing, made.at))
          val scanned = rescanned(stored(written), put.body)
          rewired(refound(scanned, Finding.Replaced.all(written.citekey, put.findings), creator), outgoing, creator)
        }

    def patch(citekey: Citekey, patch: Patch, creator: Creator)(using Granted.LibraryWrite): Either[Problems, Source] =
      val library = state.get()
      for
        current <- found(library, citekey)
        patched <- patch.written(
          current,
          wiredOf(library, current.citekey).outgoing,
          citekey,
          Source.Time.of(site.clock)
        )
        scanned = patch.body.fold(stored(patched.source))(scan => rescanned(stored(patched.source), Some(scan)))
        claimed = patch.findings.fold(scanned)(asked =>
          refound(scanned, asked.applied(scanned.citekey, findingsOf(state.get(), scanned.citekey)), creator)
        )
      yield rewired(claimed, patched.outgoing, creator)

    def edges(citekey: Citekey): Either[Problems, Edge.Wired] =
      val library = state.get()
      found(library, citekey).map(source => wiredOf(library, source.citekey))

    def resolve(creator: Creator)(using Granted.LibraryWrite): Either[Problems, Edge.Count] =
      val library = state.get()
      val at = Source.Time.of(site.clock)
      val targets = library.unresolved.flatMap(_.to.target).toSet
      val chosen = Source.Link.chosen(links(library, targets))
      val moved = Edge.Unresolved.moved(library.unresolved, chosen, creator, Edge.Time.lift.carried(at))
      val gone = moved.map(_.parked).toSet
      val _ = state.updateAndGet((now: LibraryState) =>
        now
          .modify(_.unresolved)
          .using(_.filterNot(gone))
          .modify(_.edges)
          .using(edges => joined(edges, moved.map(_.resolved)))
          .modify(_.sources)
          .using(touched(_, moved.map(_.resolved.from).toSet, at))
      )
      Right(Edge.Count.of(moved))

    private def touched(sources: Map[Citekey, Source], citing: Set[Citekey], at: Source.Time): Map[Citekey, Source] =
      sources.map((citekey, source) =>
        citekey -> (if citing.contains(citekey) then source.modify(_.updated).setTo(at) else source)
      )

    private def wiredOf(library: LibraryState, citekey: Citekey): Edge.Wired =
      Edge.Wired(
        resolved = library.edges.filter(_.from == citekey),
        parked = library.unresolved.filter(_.from == citekey)
      )

    private def joined(edges: Vector[Edge], added: Vector[Edge]): Vector[Edge] =
      val held = edges.map(edge => (edge.from, edge.to, edge.kind)).toSet
      edges ++ added
        .filterNot(edge => held.contains((edge.from, edge.to, edge.kind)))
        .distinctBy(edge => (edge.from, edge.to, edge.kind))

    private def rewired(source: Source, outgoing: Vector[Edge.Outgoing], creator: Creator): Source =
      val library = state.get()
      val known = links(library, outgoing.flatMap(_.to.citekey).toSet)
      val wired = site.wired(source.citekey, outgoing, known, creator, source.updated)
      val itself = Edge.Name.of(source.citekey)
      val waiting = library.unresolved.filter(edge => edge.to == itself && edge.from != source.citekey)
      val promoted = waiting.map(edge =>
        Edge(
          from = edge.from,
          to = source.citekey,
          kind = edge.kind,
          creator = edge.creator,
          created = Some(Edge.Time.lift.carried(source.updated))
        )
      )
      val _ = state.updateAndGet((now: LibraryState) =>
        now
          .modify(_.edges)
          .using(edges => joined(edges.filterNot(_.from == source.citekey) ++ wired.resolved, promoted))
          .modify(_.unresolved)
          .using(parked =>
            parked.filterNot(edge => edge.from == source.citekey || waiting.contains(edge)) ++ wired.parked
          )
          .modify(_.sources)
          .using(touched(_, waiting.map(_.from).toSet, source.updated))
      )
      source

    private def links(library: LibraryState, names: Set[Citekey]): Vector[Source.Link] =
      names.toVector.flatMap { name =>
        library.sources.keys.toVector.collect {
          case citekey if citekey == name =>
            Source.Link(name = name, citekey = citekey, rank = Source.Link.Rank.Exact)
          case citekey if citekey.continues(name) =>
            Source.Link(name = name, citekey = citekey, rank = Source.Link.Rank.Prefix)
        } ++ library.renamed
          .get(name)
          .map(current => Source.Link(name = name, citekey = current, rank = Source.Link.Rank.Former))
      }

    private def findingsOf(library: LibraryState, citekey: Citekey): Vector[Finding] =
      library.findings.filter(_.citekey == citekey)

    private def refound(source: Source, replaced: Finding.Replaced, creator: Creator): Source =
      val settled = site.settled(source.citekey, replaced, findingsOf(state.get(), source.citekey), creator)
      val _ = state.updateAndGet((library: LibraryState) =>
        library.modify(_.findings).using(_.filterNot(_.citekey == source.citekey) ++ settled)
      )
      source

    private def stored(source: Source): Source =
      val _ = state.updateAndGet((library: LibraryState) =>
        library.modify(_.sources).using(_.updated(source.citekey, source))
      )
      source

    private def rescanned(source: Source, scan: Option[Body.Text]): Source =
      val body = site.cut(scan)
      val _ = state.updateAndGet((library: LibraryState) =>
        library
          .modify(_.scans)
          .using(scans => scan.fold(scans - source.citekey)(scans.updated(source.citekey, _)))
          .modify(_.bodies)
          .using(bodies =>
            if body.chunks.isEmpty then bodies - source.citekey else bodies.updated(source.citekey, body)
          )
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
