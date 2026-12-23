package com.histmersion
package domain.library.collections

import domain.kernel.creator.Creator
import domain.kernel.grant.Granted
import domain.kernel.problem.{Outcome, Problem, Problems}
import domain.library.Citekey
import domain.library.acquisition.Acquiring
import domain.library.collections.Collection.Audit
import domain.library.ingest.{Ingest, Originals, Upload}
import domain.library.sources.{Patch, Put, Source, SourceService}
import util.jobs.Job
import util.nonempty.NonEmptyVector

import hearth.kindlings.optics.syntax.*

import scala.caps.SharedCapability

trait Collections extends SharedCapability:
  def list: Either[Problems, Vector[Collection.Info]]
  def info(name: Collection.Name): Either[Problems, Collection.Info]
  def search(
      name: Collection.Name,
      query: Collection.Query,
      unlinked: Collections.Unlinked
  ): Either[Problems, Collection.Search]
  def item(name: Collection.Name, id: Collection.Id): Either[Problems, Collection.Item]
  def receive(item: Collection.Item, requested: Option[Citekey], creator: Creator)(using
      Granted.LibraryWrite
  ): Either[Problems, Collections.Imported]
  def auditItems(items: Vector[Collection.Item]): Either[Problems, Audit]
  def importItem(name: Collection.Name, asked: Collection.Import, creator: Creator)(using
      Granted.LibraryWrite
  ): Either[Problems, Collections.Imported]
  def link(name: Collection.Name, citekey: Citekey, id: Collection.Id, creator: Creator)(using
      Granted.LibraryWrite
  ): Either[Problems, Source]
  def push(name: Collection.Name, citekey: Citekey, mode: Collections.Push, creator: Creator)(using
      Granted.LibraryWrite
  ): Either[Problems, Collections.Pushed]
  def update(name: Collection.Name, citekey: Citekey, creator: Creator)(using
      Granted.LibraryWrite
  ): Either[Problems, Collections.Updated]
  def set(name: Collection.Name, id: Collection.Id, fields: Vector[Collection.Field], creator: Creator)(using
      Granted.LibraryWrite
  ): Either[Problems, Unit]
  def gaps(name: Collection.Name, limit: Option[Collection.Limit]): Either[Problems, Vector[Collections.Gap]]
  def pending(limit: Option[Collection.Limit]): Either[Problems, Vector[Collections.Gap]]
  def stored(citekey: Citekey): Either[Problems, Collections.Gap]
  def sync(name: Collection.Name, limit: Option[Collection.Limit], mode: Collection.Mode, creator: Creator)(using
      Granted.LibraryWrite
  ): Either[Problems, Collections.Synced]
  def linked: Either[Problems, Vector[Source]]
  def audit(name: Collection.Name): Either[Problems, Audit]
  def updateAll(name: Collection.Name, mode: Collection.Mode, creator: Creator)(using
      Granted.LibraryWrite
  ): Either[Problems, Vector[Collections.UpdateRow]]

object Collections:
  enum Unlinked derives CanEqual:
    case All, Unlinked
  enum Push derives CanEqual:
    case Add, Replace
  final case class Imported(
      source: Source,
      previous: Option[Source.CalibreId],
      job: Option[Job],
      problems: Vector[Problem],
      created: Acquiring.Created,
      file: Option[Collection.Copy]
  )
  final case class Pushed(source: Source, id: Collection.Id, replaced: Option[Upload.Extension])
  final case class Updated(source: Source, id: Collection.Id, changes: Vector[Collection.Change])
  final case class Gap(source: Source, original: Option[Originals.File], isbn: Option[Source.Isbn])
  final case class PushedOne(citekey: Citekey, result: Either[Problems, Pushed])
  final case class Synced(gaps: Vector[Gap], mode: Collection.Mode, pushes: Vector[PushedOne])
  enum UpdateState derives CanEqual:
    case WouldChange, Updated, UpToDate, Shared, Missing, Failed
  final case class UpdateRow(
      id: Collection.Id,
      citekeys: Vector[Citekey],
      state: UpdateState,
      changes: Vector[Collection.Change],
      problems: Vector[Problem]
  )

  def apply(
      sources: SourceService,
      provider: Collection.Provider,
      originals: Originals,
      queue: Ingest.Queue
  ): Collections =
    Implementation(sources, provider, originals, queue)

  final class InMemory(
      sources: SourceService.InMemory,
      provider: Collection.Provider,
      originals: Originals,
      queue: Ingest.Queue
  ) extends Collections:
    private val implementation = Implementation(sources, provider, originals, queue)
    export implementation.*

  final private class Implementation(
      sources: SourceService,
      provider: Collection.Provider,
      originals: Originals,
      queue: Ingest.Queue
  ) extends Collections:
    def list: Either[Problems, Vector[Collection.Info]] = provider.list
    def info(name: Collection.Name): Either[Problems, Collection.Info] = provider.info(name)
    def item(name: Collection.Name, id: Collection.Id): Either[Problems, Collection.Item] = provider.item(name, id)

    def auditItems(items: Vector[Collection.Item]): Either[Problems, Audit] =
      linked.map(records => Audit.of(records, items))

    def receive(item: Collection.Item, requested: Option[Citekey], creator: Creator)(using
        Granted.LibraryWrite
    ): Either[Problems, Imported] =
      received(Collection.Name.calibre, item, requested, creator)

    def linked: Either[Problems, Vector[Source]] = all.map(_.filter(_.calibre.flatMap(_.numeric).isDefined))

    def audit(name: Collection.Name): Either[Problems, Audit] =
      for
        _ <- linking(name)
        records <- linked
        items <- provider.search(name, Collection.Query(None, None))
      yield Audit.of(records, items)

    def updateAll(name: Collection.Name, mode: Collection.Mode, creator: Creator)(using
        Granted.LibraryWrite
    ): Either[Problems, Vector[UpdateRow]] =
      for
        _ <- linking(name)
        records <- linked
        groups = records
          .flatMap(source =>
            source.calibre.map(Collection.Id.lift.carried(_)).flatMap(Collection.Id.numeric).map(_ -> source)
          )
          .groupMap(_._1)(_._2)
          .toVector
          .sortBy(group => Collection.Id.ordinal(group._1))
        proposed <- groups
          .collect { case (id, Vector(source)) => id -> source }
          .foldLeft[Either[Problems, Vector[Collection.Proposed]]](Right(Vector.empty)) { (previous, group) =>
            for
              entries <- previous
              record <- metadata(group._2)
            yield entries :+ Collection.Proposed(group._1, record)
          }
        updated <- if proposed.isEmpty then Right(Vector.empty) else provider.updateAll(name, proposed, mode)
      yield groups.map { (id: Collection.Id, sources: Vector[Source]) =>
        val keys = sources.map(_.citekey).sorted
        if sources.size > 1 then UpdateRow(id, keys, UpdateState.Shared, Vector.empty, Vector.empty)
        else
          val result: Either[Problems, Vector[Collection.Change]] = updated.find(_.id == id) match
            case None        => Left(NonEmptyVector.one(Collection.Problem.Missing(name, id)))
            case Some(entry) => entry.changes
          result match
            case Right(changes) =>
              UpdateRow(
                id,
                keys,
                if changes.isEmpty then UpdateState.UpToDate
                else if mode == Collection.Mode.Apply then UpdateState.Updated
                else UpdateState.WouldChange,
                changes,
                Vector.empty
              )
            case Left(problems) =>
              UpdateRow(
                id,
                keys,
                if problems.toVector.forall(_.outcome == Outcome.NotFound) then UpdateState.Missing
                else UpdateState.Failed,
                Vector.empty,
                problems.toVector
              )
      }

    private def all: Either[Problems, Vector[Source]] =
      sources.citekeys.flatMap(keys => sources.known(keys.toSet, Set.empty)).map(_.sources.sortBy(_.citekey))

    private def metadata(source: Source): Either[Problems, Collection.Metadata] =
      sources.isbn(source.citekey).map(isbn => Collection.Metadata.of(source, isbn))

    private def linking(name: Collection.Name): Either[Problems, Unit] =
      if name == Collection.Name.calibre then provider.info(name).map(_ => ())
      else Left(NonEmptyVector.one(Collection.Problem.Linking(name)))

    private def limit(limit: Option[Collection.Limit]): Either[Problems, Unit] =
      Either.cond(limit.forall(Collection.Limit.positive), (), NonEmptyVector.one(Collection.Problem.LimitPositive))

    def search(
        name: Collection.Name,
        query: Collection.Query,
        unlinked: Unlinked
    ): Either[Problems, Collection.Search] =
      for
        _ <- limit(query.limit)
        _ <- Either.cond(
          query.text.isDefined || unlinked == Unlinked.Unlinked,
          (),
          NonEmptyVector.one(Collection.Problem.QueryRequired)
        )
        result <- unlinked match
          case Unlinked.All =>
            provider.search(name, query).map(items => Collection.Search(items, Collection.Size.count(items)))
          case Unlinked.Unlinked =>
            for
              _ <- linking(name)
              records <- linked
              ids = records.flatMap(_.calibre.map(Collection.Id.lift.carried(_)).flatMap(Collection.Id.numeric)).toSet
              items <- provider.search(name, query.modify(_.limit).setTo(None))
              unmatched = items.filterNot(item => Collection.Id.numeric(item.id).exists(ids.contains))
            yield Collection.Search(
              Collection.Limit.take(query.limit.orElse(Some(Collection.Limit(20))), unmatched),
              Collection.Size.count(unmatched)
            )
      yield result

    def link(name: Collection.Name, citekey: Citekey, id: Collection.Id, creator: Creator)(using
        Granted.LibraryWrite
    ): Either[Problems, Source] =
      for
        _ <- linking(name)
        item <- provider.item(name, id)
        result <- record(citekey, item.id, creator)
      yield result

    private def record(citekey: Citekey, id: Collection.Id, creator: Creator)(using
        Granted.LibraryWrite
    ): Either[Problems, Source] =
      sources.patch(
        citekey,
        Patch.empty.modify(_.metadata.calibre).setTo(Some(Source.CalibreId.lift.carried(id))),
        creator
      )

    private def received(name: Collection.Name, item: Collection.Item, requested: Option[Citekey], creator: Creator)(
        using Granted.LibraryWrite
    ): Either[Problems, Imported] =
      for
        _ <- Either.cond(
          item.access == Collection.Access.Open,
          (),
          NonEmptyVector.one(Collection.Problem.LendingOnly(item.id))
        )
        _ <- Either.cond(
          name != Collection.Name.calibre || item.metadata.valid,
          (),
          NonEmptyVector.one(Collection.Problem.MetadataRequired(item.id))
        )
        citekey <- requested
          .orElse(item.metadata.proposed)
          .toRight(NonEmptyVector.one(Collection.Problem.NoCitekey(item.id)))
        existing <- sources.get(citekey) match
          case Right(source) => Right(Some(source))
          case Left(problems) if problems.toVector.forall {
                case Source.Problem.Missing(_) => true
                case _                         => false
              } =>
            Right(None)
          case Left(problems) => Left(problems)
        _ <- Either.cond(
          name != Collection.Name.calibre || requested.isDefined || existing.isEmpty || existing
            .flatMap(_.calibre)
            .contains(Source.CalibreId.lift.carried(item.id)),
          (),
          NonEmptyVector.one(Collection.Problem.Collision(citekey, item.id))
        )
        source <- existing match
          case None         => sources.put(citekey, Collections.put(name, item, citekey), creator)
          case Some(stored) => sources.patch(citekey, Collections.patch(name, item, stored), creator)
      yield Imported(
        source,
        existing.flatMap(_.calibre).filterNot(value => value == Source.CalibreId.lift.carried(item.id)),
        None,
        Vector.empty,
        if existing.isEmpty then Acquiring.Created.New else Acquiring.Created.Existing,
        None
      )

    def importItem(name: Collection.Name, asked: Collection.Import, creator: Creator)(using
        Granted.LibraryWrite
    ): Either[Problems, Imported] =
      for
        item <- provider.item(name, asked.id)
        imported <- received(name, item, asked.citekey, creator)
      yield
        val conversion = if asked.convert == Collection.Mode.Apply then
          provider
            .original(name, item.id, asked.format)
            .flatMap(copy =>
              queue
                .enqueue(Ingest(imported.source.citekey, Ingest.Force.Safe, asked.acquireItem), copy.upload, creator)
                .map(job => (copy, job))
            )
            .map(Some(_))
        else Right(None)
        Imported(
          imported.source,
          imported.previous,
          conversion.toOption.flatten.map(_._2),
          conversion.left.toOption.toVector.flatMap(_.toVector),
          imported.created,
          conversion.toOption.flatten.map(_._1)
        )

    private def original(source: Source): Either[Problems, Originals.Download] =
      source.sha256
        .fold[Either[Problems, Option[Originals.Download]]](Right(None))(originals.read)
        .flatMap(_.toRight(NonEmptyVector.one(Originals.Problem.Missing(source.citekey))))

    def push(name: Collection.Name, citekey: Citekey, mode: Push, creator: Creator)(using
        Granted.LibraryWrite
    ): Either[Problems, Pushed] =
      for
        _ <- linking(name)
        source <- sources.get(citekey)
        _ <- Either.cond(
          mode == Push.Replace || source.authors.nonEmpty,
          (),
          NonEmptyVector.one(Collection.Problem.NoAuthors(source.citekey))
        )
        file <- original(source)
        copy = Collection.Copy(Upload(file.name, file.bytes), Source.Provenance("original"), None)
        result <- mode match
          case Push.Add =>
            for
              proposed <- metadata(source)
              id <- provider.add(name, proposed, copy)
              recorded <- record(citekey, id, creator)
            yield Pushed(recorded, id, None)
          case Push.Replace =>
            for
              id <- source.calibre
                .map(Collection.Id.lift.carried(_))
                .flatMap(Collection.Id.numeric)
                .toRight(NonEmptyVector.one(Collection.Problem.Unlinked(citekey)))
              _ <- provider.replace(name, id, copy)
            yield Pushed(source, id, Some(file.name.extension))
      yield result

    def update(name: Collection.Name, citekey: Citekey, creator: Creator)(using
        Granted.LibraryWrite
    ): Either[Problems, Updated] =
      for
        _ <- linking(name)
        source <- sources.get(citekey)
        id <- source.calibre
          .map(Collection.Id.lift.carried(_))
          .flatMap(Collection.Id.numeric)
          .toRight(NonEmptyVector.one(Collection.Problem.Unlinked(citekey)))
        record <- metadata(source)
        changed <- provider.update(name, id, record)
      yield Updated(source, id, changed)

    def set(name: Collection.Name, id: Collection.Id, fields: Vector[Collection.Field], creator: Creator)(using
        Granted.LibraryWrite
    ): Either[Problems, Unit] =
      linking(name).flatMap(_ => provider.set(name, id, fields))

    def gaps(name: Collection.Name, maximum: Option[Collection.Limit]): Either[Problems, Vector[Gap]] =
      linking(name).flatMap(_ => pending(maximum))

    def pending(maximum: Option[Collection.Limit]): Either[Problems, Vector[Gap]] =
      for
        _ <- limit(maximum)
        records <- all
        result <- Collection.Limit
          .take(maximum, records.filter(_.calibre.isEmpty))
          .foldLeft[Either[Problems, Vector[Gap]]](Right(Vector.empty)) { (found, source) =>
            for
              previous <- found
              gap <- held(source)
            yield previous :+ gap
          }
      yield result

    def stored(citekey: Citekey): Either[Problems, Gap] = sources.get(citekey).flatMap(held)

    private def held(source: Source): Either[Problems, Gap] =
      for
        original <- originals.files(source.sha256, Vector.empty).map(_.find(_.area == Originals.Area.Original))
        isbn <- sources.isbn(source.citekey)
      yield Gap(source, original, isbn)

    def sync(name: Collection.Name, limit: Option[Collection.Limit], mode: Collection.Mode, creator: Creator)(using
        Granted.LibraryWrite
    ): Either[Problems, Synced] =
      gaps(name, limit).map { found =>
        val pushes = if mode == Collection.Mode.Preview then Vector.empty
        else
          found
            .filter(_.original.isDefined)
            .map(gap => PushedOne(gap.source.citekey, push(name, gap.source.citekey, Push.Add, creator)))
        Synced(found, mode, pushes)
      }

  private def put(name: Collection.Name, item: Collection.Item, citekey: Citekey): Put =
    Acquiring
      .put(citekey, None, None, None, Vector.empty)
      .modify(_.title)
      .setTo(item.metadata.title.fold(Source.Title.lift.carried(citekey))(Source.Title.lift.carried(_)))
      .modify(_.authors)
      .setTo(item.metadata.authors.map(Source.Author.lift.carried(_)))
      .modify(_.tags)
      .setTo(item.metadata.tags.map(Source.Tag.lift.carried(_)))
      .modify(_.year)
      .setTo(item.metadata.year)
      .modify(_.venue)
      .setTo(item.metadata.publisher.map(Source.Venue.lift.carried(_)))
      .modify(_.doi)
      .setTo(item.metadata.identifiers.get(Collection.Text("doi")).map(Source.Doi.lift.carried(_)))
      .modify(_.summary)
      .setTo(item.metadata.description.flatMap(Collection.Text.summary))
      .modify(_.provenance)
      .setTo(Some(Collection.Name.provenance(name)))
      .modify(_.calibre)
      .setTo(Option.when(name == Collection.Name.calibre)(Source.CalibreId.lift.carried(item.id)))

  private def patch(name: Collection.Name, item: Collection.Item, source: Source): Patch =
    Patch.empty
      .modify(_.metadata)
      .setTo(
        Patch.Metadata.unchanged
          .modify(_.title)
          .setTo(item.metadata.title.map(Source.Title.lift.carried(_)))
          .modify(_.authors)
          .setTo(Some(item.metadata.authors.map(Source.Author.lift.carried(_))))
          .modify(_.year)
          .setTo(item.metadata.year)
          .modify(_.venue)
          .setTo(item.metadata.publisher.map(Source.Venue.lift.carried(_)))
          .modify(_.doi)
          .setTo(item.metadata.identifiers.get(Collection.Text("doi")).map(Source.Doi.lift.carried(_)))
          .modify(_.calibre)
          .setTo(Option.when(name == Collection.Name.calibre)(Source.CalibreId.lift.carried(item.id)))
      )
      .modify(_.summary)
      .setTo(
        Option
          .when(source.summary.flatMap(_.present).isEmpty)(item.metadata.description.flatMap(Collection.Text.summary))
          .flatten
      )
