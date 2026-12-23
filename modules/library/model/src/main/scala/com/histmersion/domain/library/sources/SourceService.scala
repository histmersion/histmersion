package com.histmersion
package domain.library.sources

import domain.catalogue.places.FindingPlaces
import domain.kernel.creator.Creator
import domain.kernel.database.{ReadTx, Transactor, WriteTx}
import domain.kernel.entity.{Id, IdSource}
import domain.kernel.grant.Granted
import domain.kernel.paging.Paging
import domain.kernel.problem.Problems
import domain.library.{Citekey, LibraryState}
import domain.library.checks.Check
import domain.library.citations.Edge
import domain.library.findings.Finding
import domain.library.sources.exchange.SourceExchange
import kernel.Words
import util.data.diagnostics.Figure
import util.data.exchange.Bundle
import util.data.maintenance.Maintenance
import util.database.{SharedState, Writes}
import util.identity.{Origin, Record}
import util.nonempty.NonEmptyVector

import hearth.kindlings.optics.syntax.*

import java.time.Clock
import java.util.concurrent.atomic.AtomicReference

import scala.annotation.tailrec

trait SourceService:
  def restored(origin: Id[Origin])(using Granted.SettingsWrite, Writes.Quiet): Either[Problems, Unit]
  def guarded(using ReadTx): Either[Problems, Maintenance.Rows]
  def figures: Either[Problems, Source.Figures]
  def reindexed(slice: Maintenance.Slice, budget: Check.Budget, creator: Creator)(using
      Granted.SettingsWrite
  ): Either[Problems, Maintenance.Reindexed]
  def isbn(citekey: Citekey): Either[Problems, Option[Source.Isbn]]
  def holders(sha256: Source.Sha256): Either[Problems, Vector[Citekey]]
  def holdingDois(dois: Set[Source.Doi]): Either[Problems, Map[Source.Doi, Citekey]]
  def get(citekey: Citekey): Either[Problems, Source]
  def current(citekey: Citekey): Either[Problems, Option[Citekey]]
  def body(citekey: Citekey): Either[Problems, Body]
  def scan(citekey: Citekey): Either[Problems, Option[Body.Text]]
  def findings(citekey: Citekey): Either[Problems, Vector[Finding]]
  def read(citekey: Citekey, asked: Body.Asked): Either[Problems, Body.Slice]
  def mentions(citekey: Citekey): Either[Problems, Vector[ArticleMentions.Mention]]
  def passages(citekey: Citekey, asked: Passages.Asked): Either[Problems, Passages]
  def citekeys: Either[Problems, Vector[Citekey]]
  def noting(slug: ArticleMentions.Slug): Either[Problems, Vector[ArticleMentions.Noting]]
  def aliases: Either[Problems, Vector[Source.Alias]]
  def linked(names: Set[Citekey]): Either[Problems, Map[Citekey, Citekey]]
  def unread(read: Source.Read, page: Paging): Either[Problems, Paging.Paged[Source]]
  def known(citekeys: Set[Citekey], uids: Set[Id[Record]]): Either[Problems, Source.Known]
  def put(citekey: Citekey, put: Put, creator: Creator)(using Granted.LibraryWrite): Either[Problems, Source]
  def converted(citekey: Citekey, scan: Body.Text, sha256: Source.Sha256, creator: Creator)(using
      Granted.LibraryWrite
  ): Either[Problems, Source]
  def imported(asked: Import, creator: Creator)(using Granted.LibraryWrite): Either[Problems, Import.Done]
  def carried(change: SourceExchange.Import, creator: Creator)(using
      WriteTx,
      Granted.SettingsWrite
  ): Either[Problems, Unit]
  def patch(citekey: Citekey, patch: Patch, creator: Creator)(using Granted.LibraryWrite): Either[Problems, Source]
  def licensed(citekey: Citekey, licence: Source.Licence)(using Granted.LibraryWrite): Either[Problems, Source.Licensed]
  def edges(citekey: Citekey): Either[Problems, Edge.Wired]
  def resolve(creator: Creator)(using Granted.LibraryRepair): Either[Problems, Edge.Count]
  def reindexed(citekey: Citekey)(using Granted.LibraryRepair): Either[Problems, Body]
  def rename(citekey: Citekey, to: Citekey, creator: Creator)(using Granted.LibraryWrite): Either[Problems, Rename.Done]
  def delete(citekey: Citekey, mode: Deletion.Mode, creator: Creator, expected: Option[Deletion.Expected] = None)(using
      Granted.LibraryWrite
  ): Either[Problems, Deletion]

object SourceService:
  private enum Logging derives CanEqual:
    case Record, Carried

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

  def apply(
      transactor: Transactor,
      repository: Source.Repository,
      site: Site,
      referrers: Source.Referrer.Registry
  ): SourceService =
    Implementation(transactor = transactor, repository = repository, site = site, referrers = referrers)

  private def firstHolders(rows: Vector[(Source.Doi, Citekey)]): Map[Source.Doi, Citekey] =
    rows.reverseIterator.toMap

  private def refused(problem: Rename.Problem): Problems = NonEmptyVector.one(problem)

  private def missing(citekey: Citekey): Problems = NonEmptyVector.one(Source.Problem.Missing(citekey))

  private def reindexed(pending: Vector[Source.Sized], slice: Maintenance.Slice, budget: Check.Budget)(
      rebuild: Citekey -> Either[Problems, Body]
  ): Either[Problems, Maintenance.Reindexed] =
    val budgeted = Check.Budget.selected(budget, pending.map(row => row.citekey -> row.chars))
    val selected = slice.limit.fold(budgeted)(Maintenance.Limit.bounded(_, budgeted))
    selected
      .foldLeft[Either[Problems, Vector[Body]]](Right(Vector.empty)) { (done, key) =>
        for
          bodies <- done
          body <- rebuild(key)
        yield bodies :+ body
      }
      .map { written =>
        Maintenance.Reindexed(
          sources = Maintenance.Reindexed.Sources.counted(written),
          chunks = Maintenance.Reindexed.Chunks.counted(written.flatMap(_.chunks)),
          lastCitekey = selected.lastOption.map(Maintenance.After.lift.carried(_)),
          remaining = Maintenance.Reindexed.Sources.counted(pending.drop(selected.size))
        )
      }

  final private class Implementation(
      transactor: Transactor,
      repository: Source.Repository,
      site: Site,
      referrers: Source.Referrer.Registry
  ) extends SourceService:
    private val restoredSite = AtomicReference(site)
    private def currentSite: Site = restoredSite.get()
    def restored(
        origin: Id[Origin]
    )(using granted: Granted.SettingsWrite, quiet: Writes.Quiet): Either[Problems, Unit] =
      quiet {
        val _ = restoredSite.updateAndGet((current: Site) => current.modify(_.origin).setTo(origin))
      }
    def guarded(using ReadTx): Either[Problems, Maintenance.Rows] = repository.guarded
    def figures: Either[Problems, Source.Figures] = transactor.read(repository.figures)

    def reindexed(slice: Maintenance.Slice, budget: Check.Budget, creator: Creator)(using
        Granted.SettingsWrite
    ): Either[Problems, Maintenance.Reindexed] =
      val _ = creator
      transactor
        .read(repository.bodySizes(slice.after.flatMap(Maintenance.After.normalized)))
        .flatMap(pending => SourceService.reindexed(pending, slice, budget)(rebuilding))

    def holders(sha256: Source.Sha256): Either[Problems, Vector[Citekey]] = transactor.read(repository.holders(sha256))

    def holdingDois(dois: Set[Source.Doi]): Either[Problems, Map[Source.Doi, Citekey]] =
      val lowered = dois.map(_.lowered).toVector.sorted
      if lowered.isEmpty then Right(Map.empty)
      else transactor.read(repository.holdingDois(lowered)).map(SourceService.firstHolders)

    def get(citekey: Citekey): Either[Problems, Source] =
      transactor.read(found(citekey))

    def isbn(citekey: Citekey): Either[Problems, Option[Source.Isbn]] =
      transactor.read(found(citekey).flatMap(source => repository.isbn(source.uid)))

    def current(citekey: Citekey): Either[Problems, Option[Citekey]] =
      transactor.read(located(citekey).map(_.map(_.citekey)))

    def body(citekey: Citekey): Either[Problems, Body] =
      transactor.read(found(citekey).flatMap(source => repository.body(source.citekey)))

    def scan(citekey: Citekey): Either[Problems, Option[Body.Text]] =
      transactor.read(found(citekey).flatMap(source => repository.scan(source.citekey)))

    def findings(citekey: Citekey): Either[Problems, Vector[Finding]] =
      transactor.read(found(citekey).flatMap(source => repository.findings(source.citekey)))

    def read(citekey: Citekey, asked: Body.Asked): Either[Problems, Body.Slice] =
      body(citekey).map(_.read(asked, currentSite.fullText))

    def mentions(citekey: Citekey): Either[Problems, Vector[ArticleMentions.Mention]] =
      transactor.read(found(citekey)).flatMap(source => currentSite.mentions.of(source.citekey))

    def passages(citekey: Citekey, asked: Passages.Asked): Either[Problems, Passages] =
      transactor
        .read(found(citekey).flatMap(source => repository.body(source.citekey).map(source.citekey -> _)))
        .flatMap((current, body) =>
          Passages.found(
            citekey = current,
            body = body,
            asked = asked,
            limits = currentSite.passages,
            clock = currentSite.clock
          )
        )

    def citekeys: Either[Problems, Vector[Citekey]] =
      transactor.read(repository.citekeys)

    def noting(slug: ArticleMentions.Slug): Either[Problems, Vector[ArticleMentions.Noting]] =
      transactor.read(repository.noting(slug))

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
      transactor.write(located(citekey).flatMap(current => putting(citekey, current, put, Vector.empty, creator)))

    def converted(citekey: Citekey, scan: Body.Text, sha256: Source.Sha256, creator: Creator)(using
        Granted.LibraryWrite
    ): Either[Problems, Source] =
      val made = currentSite.made(creator)
      transactor.write(
        for
          current <- located(citekey)
          source = current
            .fold(Put.scanned(citekey, scan).fresh(citekey, made))(existing =>
              existing.modify(_.updated).setTo(made.at)
            )
            .modify(_.sha256)
            .setTo(Some(sha256))
          written <- current match
            case Some(existing) => repository.rewrite(source, existing.updated)
            case None           => repository.insert(source)
          body = scan.written
          _ <- repository.rescan(written.citekey, body, currentSite.cut(body))
          _ <- repository.promote(written.citekey, written.updated)
        yield written
      )

    def imported(asked: Import, creator: Creator)(using Granted.LibraryWrite): Either[Problems, Import.Done] =
      transactor.write(
        for
          former <- repository.renamed(asked.citekey)
          _ <- former.fold[Either[Problems, Unit]](Right(()))(current =>
            Left(NonEmptyVector.one(Source.Problem.Renamed(former = asked.citekey, current = current)))
          )
          current <- repository.find(asked.citekey)
          done <-
            if current.exists(asked.stale) then Right(Import.Done.Skipped(asked.citekey))
            else putting(asked.citekey, current, asked.put, asked.numbered, creator).map(Import.Done.Written(_))
        yield done
      )

    private def putting(
        citekey: Citekey,
        current: Option[Source],
        put: Put,
        numbered: Vector[Option[Finding.Id]],
        creator: Creator
    )(using WriteTx): Either[Problems, Source] =
      val made = currentSite.made(creator)
      val key = current.fold(citekey)(_.citekey)
      for
        formers <- repository.formers(key)
        outgoing <- put.outgoing(key, formers)
        written <- current match
          case Some(stored) => repository.rewrite(put.over(stored, made.at), stored.updated)
          case None         => repository.insert(put.fresh(citekey, made))
        _ <- repository.rescan(written.citekey, put.body, currentSite.cut(put.body))
        stored <- repository.findings(written.citekey)
        _ <- refound(
          written.citekey,
          Finding.Replaced.identified(written.citekey, put.findings, numbered, stored),
          creator
        )
        _ <- rewired(written, outgoing, creator)
      yield written

    def patch(citekey: Citekey, patch: Patch, creator: Creator)(using
        Granted.LibraryWrite
    ): Either[Problems, Source] =
      val at = Source.Time.of(currentSite.clock)
      transactor.write(
        for
          current <- found(citekey)
          stored <- repository.wired(current.citekey)
          patched <- patch.written(current, stored.outgoing, citekey, at)
          written <- repository.rewrite(patched.source, current.updated)
          _ <- patch.body.fold[Either[Problems, Unit]](Right(()))(scan =>
            repository.rescan(written.citekey, Some(scan), currentSite.cut(Some(scan)))
          )
          _ <- patch.findings.fold[Either[Problems, Unit]](Right(()))(asked =>
            repository
              .findings(written.citekey)
              .flatMap(stored => refound(written.citekey, asked.applied(written.citekey, stored), creator))
          )
          _ <- rewired(written, patched.outgoing, creator)
        yield written
      )

    def licensed(citekey: Citekey, licence: Source.Licence)(using
        Granted.LibraryWrite
    ): Either[Problems, Source.Licensed] =
      val at = Source.Time.of(currentSite.clock)
      transactor.write(
        found(citekey).flatMap(current =>
          Source.Licensed.of(current, licence) match
            case kept @ Source.Licensed.Kept(_)         => Right(kept)
            case recorded @ Source.Licensed.Recorded(_) =>
              repository.license(current.citekey, licence, at = at, stored = current.updated).map(_ => recorded)
        )
      )

    def edges(citekey: Citekey): Either[Problems, Edge.Wired] =
      transactor.read(found(citekey).flatMap(source => repository.wired(source.citekey)))

    def resolve(creator: Creator)(using Granted.LibraryRepair): Either[Problems, Edge.Count] =
      val at = Source.Time.of(currentSite.clock)
      transactor.write(
        for
          parked <- repository.parked
          targets = parked.flatMap(_.to.target).toSet
          links <- if targets.isEmpty then Right(Vector.empty) else repository.linked(targets)
          moved = Edge.Unresolved.moved(parked, Source.Link.chosen(links), creator, Edge.Time.lift.carried(at))
          _ <- repository.resolve(moved, at)
        yield Edge.Count.of(moved)
      )

    def reindexed(citekey: Citekey)(using Granted.LibraryRepair): Either[Problems, Body] =
      rebuilding(citekey)

    private def rebuilding(citekey: Citekey): Either[Problems, Body] =
      transactor.write(
        for
          source <- found(citekey)
          scan <- repository.scan(source.citekey)
          body = currentSite.cut(scan)
          _ <- repository.rescan(source.citekey, scan, body)
        yield body
      )

    def rename(citekey: Citekey, to: Citekey, creator: Creator)(using
        Granted.LibraryWrite
    ): Either[Problems, Rename.Done] =
      transactor.write(renameIn(citekey = citekey, to = to, creator))

    private def renameIn(citekey: Citekey, to: Citekey, creator: Creator)(using
        WriteTx
    ): Either[Problems, Rename.Done] =
      val at = Source.Time.of(currentSite.clock)
      for
        current <- found(citekey)
        rename <- Rename.of(from = current.citekey, to = to)
        taken <- repository.find(to)
        _ <- taken.fold[Either[Problems, Unit]](Right(()))(_ => Left(refused(Rename.Problem.Taken(to))))
        aliased <- repository.renamed(to)
        back <- aliased match
          case Some(other) if other != current.citekey =>
            Left(refused(Rename.Problem.Aliased(name = to, other = other)))
          case itself => Right(itself.isDefined)
        collision <- repository.collision(to)
        _ <- collision.fold[Either[Problems, Unit]](Right(()))(id => Left(refused(Rename.Problem.Collides(id, to))))
        shorts <- shortsOf(rename.from)
        _ <- if back then repository.unalias(name = to, current = current.citekey, at) else Right(())
        findings <- repository.rekey(rename, at)
        referred <- referrers.renamed(rename, shorts, creator)
        promoted <- promotedTo(to, at)
        mentioning <- repository.mentioning(rename.needle)
        retexts = mentioning.flatMap(Rename.Retext.of(rename, shorts))
        _ <- retexts.foldLeft[Either[Problems, Unit]](Right(()))((done, retext) =>
          done.flatMap(_ => repository.retext(retext._1, at))
        )
        _ <- repository.alias(rename, at)
        source <- found(to)
      yield Rename.Done(
        source = source,
        from = current.citekey,
        findings = findings,
        retexted = retexts.map(_._1),
        links = Rename.Count.total(retexts.map(_._2)),
        promoted = promoted,
        referred = referred
      )

    def delete(citekey: Citekey, mode: Deletion.Mode, creator: Creator, expected: Option[Deletion.Expected])(using
        Granted.LibraryWrite
    ): Either[Problems, Deletion] =
      transactor.write(deleteIn(citekey, mode, creator, expected, Logging.Record))

    private def deleteIn(
        citekey: Citekey,
        mode: Deletion.Mode,
        creator: Creator,
        expected: Option[Deletion.Expected],
        logging: Logging
    )(using
        WriteTx
    ): Either[Problems, Deletion] =
      val at = Source.Time.of(currentSite.clock)
      for
        current <- found(citekey)
        formers <- repository.formers(current.citekey)
        _ <- expected.fold[Either[Problems, Unit]](Right(()))(_.checked(current, formers))
        aliases = formers.toVector.sorted
        keys = current.citekey +: aliases
        counted <- repository.counted(current.citekey)
        citing <- repository.citing(current.citekey)
        shorts <- shortsOf(current.citekey)
        report <- referrers.report(Deletion.Report.counted(counted), current, keys, shorts)
        sharing <- current.sha256.fold[Either[Problems, Vector[Citekey]]](Right(Vector.empty))(repository.holders)
        deletion = Deletion(
          source = current,
          mode = mode,
          aliases = aliases,
          edgesIn = citing,
          report = report,
          sharing =
            if sharing.exists(_ != current.citekey) then Deletion.Sharing.Shared else Deletion.Sharing.Unshared
        ).planned(expected)
        done <- mode match
          case Deletion.Mode.DryRun => Right(deletion)
          case Deletion.Mode.Apply  =>
            for
              _ <- deletion.refusal.toLeft(())
              _ <- referrers.deleting(current, keys)
              _ <- repository.remove(current.citekey, citing, creator, at)
              entry <- if logging == Logging.Record then referrers.recorded(deletion) else Right(None)
            yield deletion.modify(_.logEntry).setTo(entry)
      yield done

    def carried(change: SourceExchange.Import, creator: Creator)(using
        WriteTx,
        Granted.SettingsWrite
    ): Either[Problems, Unit] =
      change match
        case SourceExchange.Import.Stored(source, expected, isbns) =>
          for
            known <- repository.known(Set.empty, Set(source.uid))
            old = known.sources.headOption
            _ <- Either.cond(
              old.map(_.updated) == expected,
              (),
              NonEmptyVector.one(Bundle.Refused.ConcurrentSnapshot)
            )
            moved <- old.filter(_.citekey != source.citekey) match
              case None           => Right(old)
              case Some(previous) =>
                renameIn(citekey = previous.citekey, to = source.citekey, creator).map(done => Some(done.source))
            imported = moved.fold(source)(previous =>
              source
                .modify(_.creator)
                .setTo(previous.creator)
                .modify(_.licence)
                .setTo(previous.licence)
                .modify(_.calibre)
                .setTo(previous.calibre)
            )
            _ <- repository.carried(imported, moved.map(_.updated), isbns)
          yield ()
        case SourceExchange.Import.Scanned(key, scan, body) => repository.rescan(key, scan, body)
        case SourceExchange.Import.Rewired(key, wired, at)  => repository.rewire(key, wired, at)
        case SourceExchange.Import.Aliased(alias)           =>
          for
            parent <- repository.known(Set.empty, Set(alias.uid))
            target <- parent.sources.headOption.toRight(
              NonEmptyVector.one(Bundle.Refused.ConcurrentSnapshot)
            )
            held <- repository.renamed(alias.value.former)
            _ <-
              if held.nonEmpty || alias.value.former == target.citekey then Right(())
              else
                Rename
                  .of(from = alias.value.former, to = target.citekey)
                  .flatMap(rename => repository.alias(rename, alias.created))
          yield ()
        case SourceExchange.Import.Found(finding)     => repository.carriedFinding(finding)
        case SourceExchange.Import.RemovedSource(key) =>
          deleteIn(key, Deletion.Mode.Apply, creator, None, Logging.Carried).map(_ => ())
        case SourceExchange.Import.RemovedFinding(uid) => repository.removeFinding(uid)

    private def shortsOf(citekey: Citekey)(using ReadTx): Either[Problems, Set[Citekey]] =
      val forms = citekey.shortForms.toSet
      if forms.isEmpty then Right(Set.empty)
      else
        repository
          .linked(forms)
          .map(links => Source.Link.chosen(links).collect { case (name, now) if now == citekey => name }.toSet)

    private def promotedTo(to: Citekey, at: Source.Time)(using WriteTx): Either[Problems, Rename.Count] =
      for
        waiting <- repository.waiting(to)
        names = waiting.flatMap(name => name.citekey.map(_ -> name)).toMap
        links <- if names.isEmpty then Right(Vector.empty) else repository.linked(names.keySet)
        reaching = Source.Link.chosen(links).collect { case (name, now) if now == to => names(name) }.toVector
        counts <- reaching.foldLeft[Either[Problems, Vector[Rename.Count]]](Right(Vector.empty))((done, name) =>
          done.flatMap(counted => repository.promoteAs(name, to, at).map(counted :+ _))
        )
      yield Rename.Count.total(counts)

    private def rewired(written: Source, outgoing: Vector[Edge.Outgoing], creator: Creator)(using
        WriteTx
    ): Either[Problems, Unit] =
      val names = outgoing.flatMap(_.to.citekey).toSet
      for
        links <- if names.isEmpty then Right(Vector.empty) else repository.linked(names)
        wired = currentSite.wired(written.citekey, outgoing, links, creator, written.updated)
        _ <- repository.rewire(written.citekey, wired, written.updated)
        _ <- repository.promote(written.citekey, written.updated)
      yield ()

    private def refound(citekey: Citekey, replaced: Finding.Replaced, creator: Creator)(using
        WriteTx
    ): Either[Problems, Unit] =
      repository
        .findings(citekey)
        .flatMap(stored => repository.refind(citekey, currentSite.settled(citekey, replaced, stored, creator)))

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

  final class InMemory(
      state: SharedState[LibraryState],
      initial: Site,
      referrers: Source.Referrer.Holding = Source.Referrer.Holding.none,
      placement: Option[FindingPlaces.Holding] = None
  ) extends SourceService:
    private val restoredSite = AtomicReference(initial)
    private def site: Site = restoredSite.get()
    def restored(
        origin: Id[Origin]
    )(using granted: Granted.SettingsWrite, quiet: Writes.Quiet): Either[Problems, Unit] =
      quiet {
        val _ = restoredSite.updateAndGet((current: Site) => current.modify(_.origin).setTo(origin))
      }
    def guarded(using ReadTx): Either[Problems, Maintenance.Rows] = Right(
      Maintenance.Rows.counted(state.get().sources.values.toVector)
    )
    def figures: Either[Problems, Source.Figures] =
      val library = state.get()
      Right(
        Source.Figures(
          sources = Figure.Count.size(library.sources.values),
          findings = Figure.Count.size(library.findings)
        )
      )

    def reindexed(slice: Maintenance.Slice, budget: Check.Budget, creator: Creator)(using
        Granted.SettingsWrite
    ): Either[Problems, Maintenance.Reindexed] =
      val _ = creator
      val library = state.get()
      val after = slice.after.flatMap(Maintenance.After.normalized)
      val pending = library.sources.keys.toVector.sorted
        .filter(key =>
          after.forall(cursor => summon[Ordering[Maintenance.After]].lt(cursor, Maintenance.After.lift.carried(key)))
        )
        .map(key => Source.Sized(key, library.scans.get(key).fold(Body.Chars(0))(_.chars)))
      SourceService.reindexed(pending, slice, budget)(rebuilding)

    def holders(sha256: Source.Sha256): Either[Problems, Vector[Citekey]] =
      Right(state.get().sources.valuesIterator.filter(_.sha256.contains(sha256)).map(_.citekey).toVector.sorted)

    def holdingDois(dois: Set[Source.Doi]): Either[Problems, Map[Source.Doi, Citekey]] = {
      val lowered = dois.map(_.lowered)
      Right(
        SourceService.firstHolders(
          state
            .get()
            .sources
            .valuesIterator
            .flatMap(source => source.doi.map(_.lowered).filter(lowered.contains).map(_ -> source.citekey))
            .toVector
            .sorted
        )
      )
    }

    def get(citekey: Citekey): Either[Problems, Source] =
      found(state.get(), citekey)

    def isbn(citekey: Citekey): Either[Problems, Option[Source.Isbn]] = {
      val library = state.get()
      found(library, citekey).map(source => library.isbns.getOrElse(source.uid, Vector.empty).sorted.headOption)
    }

    def current(citekey: Citekey): Either[Problems, Option[Citekey]] =
      Right(located(state.get(), citekey).map(_.citekey))

    def body(citekey: Citekey): Either[Problems, Body] = {
      val library = state.get()
      found(library, citekey).map(source => bodyOf(library, source.citekey))
    }

    def scan(citekey: Citekey): Either[Problems, Option[Body.Text]] = {
      val library = state.get()
      found(library, citekey).map(source => library.scans.get(source.citekey))
    }

    def findings(citekey: Citekey): Either[Problems, Vector[Finding]] = {
      val library = state.get()
      found(library, citekey).map(source => findingsOf(library, source.citekey).sortBy(_.id))
    }

    def read(citekey: Citekey, asked: Body.Asked): Either[Problems, Body.Slice] =
      body(citekey).map(_.read(asked, site.fullText))

    def mentions(citekey: Citekey): Either[Problems, Vector[ArticleMentions.Mention]] =
      found(state.get(), citekey).flatMap(source => site.mentions.of(source.citekey))

    def passages(citekey: Citekey, asked: Passages.Asked): Either[Problems, Passages] = {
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
    }

    def citekeys: Either[Problems, Vector[Citekey]] =
      Right(state.get().sources.keys.toVector.sorted)

    def noting(slug: ArticleMentions.Slug): Either[Problems, Vector[ArticleMentions.Noting]] = {
      val name = Source.Notes.lift.carried(slug)
      Right(
        state
          .get()
          .sources
          .values
          .toVector
          .filter(_.notes.exists(_.linking(name)))
          .sortBy(_.citekey)
          .map(source => ArticleMentions.Noting(source.citekey, source.title))
      )
    }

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

    def known(citekeys: Set[Citekey], uids: Set[Id[Record]]): Either[Problems, Source.Known] = {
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
    }

    def put(citekey: Citekey, put: Put, creator: Creator)(using Granted.LibraryWrite): Either[Problems, Source] =
      state.joined {
        val library = state.get()
        putting(library, citekey, located(library, citekey), put, Vector.empty, creator)
      }

    def converted(citekey: Citekey, scan: Body.Text, sha256: Source.Sha256, creator: Creator)(using
        Granted.LibraryWrite
    ): Either[Problems, Source] =
      state.joined {
        val library = state.get()
        val made = site.made(creator)
        val current = located(library, citekey)
        val source = current
          .fold(Put.scanned(citekey, scan).fresh(citekey, made))(existing => existing.modify(_.updated).setTo(made.at))
          .modify(_.sha256)
          .setTo(Some(sha256))
        Right(rescanned(stored(source), scan.written))
      }

    def imported(asked: Import, creator: Creator)(using Granted.LibraryWrite): Either[Problems, Import.Done] =
      state.joined {
        val library = state.get()
        library.renamed.get(asked.citekey) match
          case Some(current) =>
            Left(NonEmptyVector.one(Source.Problem.Renamed(former = asked.citekey, current = current)))
          case None =>
            val current = library.sources.get(asked.citekey)
            if current.exists(asked.stale) then Right(Import.Done.Skipped(asked.citekey))
            else
              putting(library, asked.citekey, current, asked.put, asked.numbered, creator).map(Import.Done.Written(_))
      }

    private def putting(
        library: LibraryState,
        citekey: Citekey,
        current: Option[Source],
        put: Put,
        numbered: Vector[Option[Finding.Id]],
        creator: Creator
    ): Either[Problems, Source] =
      val made = site.made(creator)
      val key = current.fold(citekey)(_.citekey)
      put
        .outgoing(key, library.renamed.collect { case (former, now) if now == key => former }.toSet)
        .map { outgoing =>
          val written = current.fold(put.fresh(citekey, made))(existing => put.over(existing, made.at))
          val scanned = rescanned(stored(written), put.body)
          val replaced = Finding.Replaced.identified(
            written.citekey,
            put.findings,
            numbered,
            findingsOf(state.get(), written.citekey)
          )
          rewired(refound(scanned, replaced, creator), outgoing, creator)
        }

    def licensed(citekey: Citekey, licence: Source.Licence)(using
        Granted.LibraryWrite
    ): Either[Problems, Source.Licensed] =
      state.joined {
        found(state.get(), citekey).map(current =>
          Source.Licensed.of(current, licence) match
            case kept @ Source.Licensed.Kept(_)         => kept
            case recorded @ Source.Licensed.Recorded(_) =>
              val _ = stored(
                current.modify(_.licence).setTo(Some(licence)).modify(_.updated).setTo(Source.Time.of(site.clock))
              )
              recorded
        )
      }

    def patch(citekey: Citekey, patch: Patch, creator: Creator)(using Granted.LibraryWrite): Either[Problems, Source] =
      state.joined {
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
        yield
          if patch.findings.isEmpty then
            val findings = findingsOf(state.get(), claimed.citekey)
            placement.foreach(
              _.replaced(
                findings.map(finding => FindingPlaces.Finding.Id.lift.carried(finding.id)),
                findings.map(_.placement)
              )
            )
          rewired(claimed, patched.outgoing, creator)
      }

    def edges(citekey: Citekey): Either[Problems, Edge.Wired] = {
      val library = state.get()
      found(library, citekey).map(source => wiredOf(library, source.citekey))
    }

    def reindexed(citekey: Citekey)(using Granted.LibraryRepair): Either[Problems, Body] =
      rebuilding(citekey)

    private def rebuilding(citekey: Citekey): Either[Problems, Body] =
      state.joined {
        val library = state.get()
        found(library, citekey).map { source =>
          val scan = library.scans.get(source.citekey)
          val _ = rescanned(source, scan)
          site.cut(scan)
        }
      }

    def resolve(creator: Creator)(using Granted.LibraryRepair): Either[Problems, Edge.Count] =
      state.joined {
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
            .using(edges => joined(edges = edges, added = moved.map(_.resolved)))
            .modify(_.sources)
            .using(touched(_, moved.map(_.resolved.from).toSet, at))
        )
        Right(Edge.Count.of(moved))
      }

    def rename(citekey: Citekey, to: Citekey, creator: Creator)(using
        Granted.LibraryWrite
    ): Either[Problems, Rename.Done] =
      renameIn(citekey = citekey, to = to, creator)

    private def renameIn(citekey: Citekey, to: Citekey, creator: Creator): Either[Problems, Rename.Done] =
      state.joined {
        val library = state.get()
        val at = Source.Time.of(site.clock)
        for
          current <- found(library, citekey)
          rename <- Rename.of(from = current.citekey, to = to)
          _ <- if library.sources.contains(to) then Left(refused(Rename.Problem.Taken(to))) else Right(())
          back <- library.renamed.get(to) match
            case Some(other) if other != current.citekey =>
              Left(refused(Rename.Problem.Aliased(name = to, other = other)))
            case itself => Right(itself.isDefined)
          _ <- library.findings
            .find(_.id.renamed(from = to, to = to).isDefined)
            .fold[Either[Problems, Unit]](Right(()))(finding => Left(refused(Rename.Problem.Collides(finding.id, to))))
          shorts = shortsOf(library, rename.from)
          referred <- referrers.renamed(rename, shorts, creator)
        yield
          val moved = library.findings.count(_.citekey == rename.from)
          val (renamed, promoted, retexts) = published { now =>
            val withoutBack =
              if back then now.modify(_.renamed).using(_ - to).modify(_.aliasTimes).using(_ - to) else now
            val (promotedState, promoted) =
              promotedIn(referrers.rekeyed(rekeyed(withoutBack, rename, at), rename), to, at)
            val retexts = promotedState.sources.values.toVector
              .filter(source =>
                (source.summary.map(Rename.Text.lift.carried(_)).toVector ++ source.notes.map(
                  Rename.Text.lift.carried(_)
                ))
                  .exists(_.mentions(rename.needle))
              )
              .sortBy(_.citekey)
              .flatMap(source =>
                Rename.Retext.of(rename, shorts)(Source.Mentioning(source.citekey, source.summary, source.notes))
              )
            val after = promotedState
              .modify(_.sources)
              .using(sources =>
                retexts.foldLeft(sources)((kept, retext) =>
                  kept
                    .get(retext._1.citekey)
                    .fold(kept)(source =>
                      kept.updated(
                        source.citekey,
                        source
                          .modify(_.summary)
                          .setTo(retext._1.summary)
                          .modify(_.notes)
                          .setTo(retext._1.notes)
                          .modify(_.updated)
                          .setTo(at)
                      )
                    )
                )
              )
              .modify(_.renamed)
              .using(_.updated(rename.from, rename.to))
              .modify(_.aliasTimes)
              .using(_.updated(rename.from, at))
            after -> (after.sources(to), promoted, retexts)
          }
          placement.foreach(
            _.replaced(
              findingsOf(library, rename.from).map(finding => FindingPlaces.Finding.Id.lift.carried(finding.id)),
              findingsOf(state.get(), to).map(_.placement)
            )
          )
          Rename.Done(
            source = renamed,
            from = rename.from,
            findings = Rename.Count.of(moved),
            retexted = retexts.map(_._1),
            links = Rename.Count.total(retexts.map(_._2)),
            promoted = promoted,
            referred = referred
          )
      }

    def delete(citekey: Citekey, mode: Deletion.Mode, creator: Creator, expected: Option[Deletion.Expected])(using
        Granted.LibraryWrite
    ): Either[Problems, Deletion] =
      deleteIn(citekey, mode, creator, expected, Logging.Record)

    private def deleteIn(
        citekey: Citekey,
        mode: Deletion.Mode,
        creator: Creator,
        expected: Option[Deletion.Expected],
        logging: Logging
    ): Either[Problems, Deletion] =
      state.joined {
        val library = state.get()
        val at = Source.Time.of(site.clock)
        found(library, citekey).flatMap { current =>
          val key = current.citekey
          val citing =
            library.edges.filter(edge => edge.to == key && edge.from != key).sortBy(edge => (edge.from, edge.kind))
          val counted = Vector(
            Deletion.Part.Findings -> library.findings.count(_.citekey == key),
            Deletion.Part.FindingPlaces -> placement.fold(0)(
              _.located(
                findingsOf(library, key).map(finding => FindingPlaces.Finding.Id.lift.carried(finding.id))
              ).size
            ),
            Deletion.Part.EdgesOut -> library.edges.count(_.from == key),
            Deletion.Part.ParkedOut -> library.unresolved.count(_.from == key),
            Deletion.Part.EdgesIn -> citing.size,
            Deletion.Part.Chunks -> library.bodies.get(key).fold(0)(_.chunks.size),
            Deletion.Part.Aliases -> library.renamed.count((_, now) => now == key),
            Deletion.Part.Identifiers -> (current.doi
              .flatMap(_.present)
              .size + current.sha256.size + library.isbns.getOrElse(current.uid, Vector.empty).distinct.size +
              library.oclcs.getOrElse(current.uid, Vector.empty).distinct.size)
          ).map((part, rows) => Deletion.Count(part, Deletion.Rows.of(rows)))
          val aliases = library.renamed.collect { case (former, now) if now == key => former }.toVector.sorted
          val shared = library.sources.valuesIterator.exists(source =>
            source.citekey != key && source.sha256.nonEmpty && source.sha256 == current.sha256
          )
          val keys = key +: aliases
          val planning = for
            _ <- expected.fold[Either[Problems, Unit]](Right(()))(_.checked(current, aliases.toSet))
            report <- referrers.report(Deletion.Report.counted(counted), current, keys, shortsOf(library, key))
          yield Deletion(
            source = current,
            mode = mode,
            aliases = aliases,
            edgesIn = citing,
            report = report,
            sharing = if shared then Deletion.Sharing.Shared else Deletion.Sharing.Unshared
          ).planned(expected)
          planning.flatMap { planned =>
            mode match
              case Deletion.Mode.DryRun => Right(planned)
              case Deletion.Mode.Apply  =>
                for
                  _ <- planned.refusal.toLeft(())
                  _ <- referrers.deleting(current, keys)
                  done = removed(planned, citing, creator, at)
                  entry <- if logging == Logging.Record then referrers.recorded(done) else Right(None)
                yield done.modify(_.logEntry).setTo(entry)
          }
        }
      }

    def carried(change: SourceExchange.Import, creator: Creator)(using
        WriteTx,
        Granted.SettingsWrite
    ): Either[Problems, Unit] = state.joined {
      val kept = state.get()
      change match
        case SourceExchange.Import.Stored(source, expected, isbns) =>
          val old = kept.sources.values.find(_.uid == source.uid)
          for
            _ <- Either.cond(
              old.map(_.updated) == expected,
              (),
              NonEmptyVector.one(Bundle.Refused.ConcurrentSnapshot)
            )
            _ <- old
              .filter(_.citekey != source.citekey)
              .fold[Either[Problems, Unit]](Right(()))(previous =>
                renameIn(citekey = previous.citekey, to = source.citekey, creator).map(_ => ())
              )
            _ <- Either.cond(
              !state.get().sources.get(source.citekey).exists(_.uid != source.uid),
              (),
              refused(Rename.Problem.Taken(source.citekey))
            )
          yield
            val imported = old.fold(source)(previous =>
              source
                .modify(_.creator)
                .setTo(previous.creator)
                .modify(_.licence)
                .setTo(previous.licence)
                .modify(_.calibre)
                .setTo(previous.calibre)
            )
            val _ = state.updateAndGet(
              _.modify(_.sources)
                .using(_.updated(source.citekey, imported))
                .modify(_.isbns)
                .using(_.updated(source.uid, isbns.distinct.sorted))
            )
        case SourceExchange.Import.Scanned(key, scan, body) =>
          if !kept.sources.contains(key) then Left(missing(key))
          else
            state.set(
              kept
                .modify(_.scans)
                .using(values => scan.fold(values - key)(value => values.updated(key, value)))
                .modify(_.bodies)
                .using(_.updated(key, body))
            )
            Right(())
        case SourceExchange.Import.Rewired(key, wired, at) =>
          if !kept.sources.contains(key) then Left(missing(key))
          else
            state.set(
              kept
                .modify(_.edges)
                .using(wired.resolvedOver(_, key))
                .modify(_.unresolved)
                .using(wired.parkedOver(_, key))
                .modify(_.sources)
                .using(values => values.updated(key, values(key).modify(_.updated).setTo(at)))
            )
            Right(())
        case SourceExchange.Import.Aliased(alias) =>
          kept.sources.values.find(_.uid == alias.uid) match
            case None         => Left(NonEmptyVector.one(Bundle.Refused.ConcurrentSnapshot))
            case Some(parent) =>
              if !kept.renamed.contains(alias.value.former) && alias.value.former != parent.citekey then
                state.set(
                  kept
                    .modify(_.renamed)
                    .using(_.updated(alias.value.former, parent.citekey))
                    .modify(_.aliasTimes)
                    .using(_.updated(alias.value.former, alias.created))
                )
              Right(())
        case SourceExchange.Import.Found(finding) =>
          if !kept.sources.contains(finding.citekey) then Left(missing(finding.citekey))
          else
            val preserved = kept.findings
              .find(_.uid == finding.uid)
              .fold(finding)(old => finding.modify(_.creator).setTo(old.creator).modify(_.created).setTo(old.created))
            state.set(kept.modify(_.findings).using(_.filterNot(_.uid == finding.uid) :+ preserved))
            Right(())
        case SourceExchange.Import.RemovedSource(key) =>
          deleteIn(key, Deletion.Mode.Apply, creator, None, Logging.Carried).map(_ => ())
        case SourceExchange.Import.RemovedFinding(uid) =>
          state.set(kept.modify(_.findings).using(_.filterNot(_.uid == uid)))
          Right(())
    }

    private def removed(planned: Deletion, citing: Vector[Edge], creator: Creator, at: Source.Time): Deletion =
      val key = planned.source.citekey
      val previous = findingsOf(state.get(), key).map(finding => FindingPlaces.Finding.Id.lift.carried(finding.id))
      val parked = citing.map(edge => Edge.Unresolved(edge.from, Edge.Name.of(key), edge.kind, creator))
      val _ = state.updateAndGet((now: LibraryState) =>
        referrers.removed(
          now
            .modify(_.sources)
            .using(sources => touched(sources - key, citing.map(_.from).toSet, at))
            .modify(_.isbns)
            .using(_ - planned.source.uid)
            .modify(_.oclcs)
            .using(_ - planned.source.uid)
            .modify(_.findings)
            .using(_.filterNot(_.citekey == key))
            .modify(_.bodies)
            .using(_ - key)
            .modify(_.scans)
            .using(_ - key)
            .modify(_.edges)
            .using(_.filterNot(edge => edge.from == key || edge.to == key))
            .modify(_.unresolved)
            .using(kept => kept.filterNot(_.from == key) ++ parked.filterNot(kept.contains))
            .modify(_.renamed)
            .using(_.filterNot((_, now) => now == key))
            .modify(_.aliasTimes)
            .using(_.filterNot((alias, _) => planned.aliases.contains(alias))),
          planned.source,
          key +: planned.aliases
        )
      )
      placement.foreach(_.replaced(previous, Vector.empty))
      planned

    private def shortsOf(library: LibraryState, citekey: Citekey): Set[Citekey] =
      Source.Link
        .chosen(links(library, citekey.shortForms.toSet))
        .collect { case (name, now) if now == citekey => name }
        .toSet

    private def rekeyed(library: LibraryState, rename: Rename, at: Source.Time): LibraryState =
      def key(citekey: Citekey): Citekey = if citekey == rename.from then rename.to else citekey
      library
        .modify(_.sources)
        .using(sources =>
          sources
            .get(rename.from)
            .fold(sources)(source =>
              (sources - rename.from).updated(
                rename.to,
                source.modify(_.citekey).setTo(rename.to).modify(_.updated).setTo(at)
              )
            )
        )
        .modify(_.findings)
        .using(
          _.map(finding =>
            if finding.citekey != rename.from then finding
            else
              finding
                .modify(_.citekey)
                .setTo(rename.to)
                .modify(_.id)
                .setTo(rename.finding(finding.id).getOrElse(finding.id))
                .modify(_.updated)
                .setTo(Finding.Time.lift.carried(at))
          )
        )
        .modify(_.bodies)
        .using(bodies => bodies.get(rename.from).fold(bodies)(body => (bodies - rename.from).updated(rename.to, body)))
        .modify(_.scans)
        .using(scans => scans.get(rename.from).fold(scans)(scan => (scans - rename.from).updated(rename.to, scan)))
        .modify(_.edges)
        .using(_.map(edge => edge.modify(_.from).setTo(key(edge.from)).modify(_.to).setTo(key(edge.to))))
        .modify(_.unresolved)
        .using(_.map(edge => edge.modify(_.from).setTo(key(edge.from))))
        .modify(_.renamed)
        .using(_.map((former, now) => former -> key(now)))

    @tailrec private def published[A](change: LibraryState => (LibraryState, A)): A =
      val before = state.get()
      val (after, result) = change(before)
      if state.compareAndSet(before = before, after = after) then result else published(change)

    private def promotedIn(library: LibraryState, to: Citekey, at: Source.Time): (LibraryState, Rename.Count) =
      val names = library.unresolved
        .flatMap(edge => edge.to.citekey.map(_ -> edge.to))
        .filter((name, _) => name == to || to.shortForms.contains(name))
        .toMap
      val reaching =
        Source.Link.chosen(links(library, names.keySet)).collect { case (name, now) if now == to => names(name) }.toSet
      val waiting = library.unresolved.filter(edge => reaching.contains(edge.to) && edge.from != to)
      val promoted = waiting.map(edge =>
        Edge(
          from = edge.from,
          to = to,
          kind = edge.kind,
          creator = edge.creator,
          created = Some(Edge.Time.lift.carried(at))
        )
      )
      val held = library.edges.map(edge => (edge.from, edge.to, edge.kind)).toSet
      val added = promoted
        .filterNot(edge => held.contains((edge.from, edge.to, edge.kind)))
        .distinctBy(edge => (edge.from, edge.kind))
      library
        .modify(_.unresolved)
        .using(_.filterNot(waiting.contains))
        .modify(_.edges)
        .using(_ ++ added)
        .modify(_.sources)
        .using(touched(_, added.map(_.from).toSet, at)) -> Rename.Count.of(added.size)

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
          .using(edges => joined(edges = wired.resolvedOver(edges, source.citekey), added = promoted))
          .modify(_.unresolved)
          .using(parked => wired.parkedOver(parked.filterNot(waiting.contains), source.citekey))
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
      val previous = findingsOf(state.get(), source.citekey)
      val settled = site.settled(source.citekey, replaced, previous, creator)
      val _ = state.updateAndGet((library: LibraryState) =>
        library.modify(_.findings).using(_.filterNot(_.citekey == source.citekey) ++ settled)
      )
      placement.foreach(
        _.replaced(previous.map(finding => FindingPlaces.Finding.Id.lift.carried(finding.id)), settled.map(_.placement))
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
