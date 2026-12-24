package com.histmersion
package domain.catalogue.events

import domain.catalogue.places.CatalogueState
import domain.kernel.creator.Creator
import domain.kernel.database.{ReadTx, Transactor, WriteTx}
import domain.kernel.entity.{Id as EntityId, IdSource}
import domain.kernel.grant.Granted
import domain.kernel.problem.Problems
import kernel.Newtype
import util.data.exchange.{Bundle, Carried}
import util.database.SharedState
import util.identity.Record
import util.nonempty.NonEmptyVector

import hearth.kindlings.optics.syntax.*
import io.github.iltotore.iron.constraint.any.Pure

import java.time.Clock

import scala.annotation.tailrec

trait EventImportService:
  def stored(using Granted.CatalogueRead): Either[Problems, Vector[EventMerge.Stored]]
  def save(
      placed: Vector[(Event.CatalogueRecord, EventMerge.Placement)],
      read: Option[EventImportService.PartRead]
  )(using Creator)(using Granted.CatalogueWrite): Either[Problems, EventImportService.Saved]
  def records(provider: Option[Event.Catalogue])(using
      Granted.CatalogueRead
  ): Either[Problems, EventImportService.Records]
  def storedKinds(provider: Event.Catalogue)(using
      Granted.CatalogueRead
  ): Either[Problems, Map[Event.CatalogueRecord.Key, Event.Kind]]
  def partsDone(provider: Event.Catalogue)(using Granted.CatalogueRead): Either[Problems, Set[EventImportService.Part]]
  def clearParts(provider: Event.Catalogue)(using Creator)(using Granted.CatalogueWrite): Either[Problems, Unit]

object EventImportService:
  type Count = Count.T
  object Count extends Newtype[Int, Pure]:
    private[catalogue] def counted(raw: Int): Count = carry(raw)
    private[catalogue] def rawOf(value: Count): Int = unwrap(value)
    val zero: Count = carry(0)

    extension (count: Count)
      def plus(other: Count): Count = carry(unwrap(count) + unwrap(other))
      def more: Count = carry(unwrap(count) + 1)

  type Part = Part.T
  object Part extends Newtype[String, Pure]:
    private[catalogue] def lifted(raw: String): Part = carry(raw)
    private[catalogue] def rawOf(value: Part): String = unwrap(value)

    def scoped(part: Part, scope: Scope): Part = carry(s"${unwrap(part)} @ ${Scope.rawOf(scope)}")

    def within(recorded: Set[Part], scope: Scope): Set[Part] =
      val suffix = s" @ ${Scope.rawOf(scope)}"
      recorded.collect { case found if unwrap(found).endsWith(suffix) => carry(unwrap(found).dropRight(suffix.length)) }

  type Scope = Scope.T
  object Scope extends Newtype[String, Pure]:
    private[catalogue] def lifted(raw: String): Scope = carry(raw)
    private[catalogue] def rawOf(value: Scope): String = unwrap(value)

  final case class PartRead(provider: Event.Catalogue, part: Part, records: Count)

  final case class Saved(created: Count, updated: Count, rows: Count, corrections: Event.Correction.Counts)

  final case class Records(rows: Vector[Records.Row], undecodable: Count)

  object Records:
    final case class Row(eventId: Event.Id, kind: Event.Kind, record: Event.CatalogueRecord)

  final case class Target(catalogue: Option[Event.Catalogue], keys: Vector[Event.CatalogueRecord.Key])

  final case class Group(
      eventId: Event.Id,
      records: NonEmptyVector[Event.CatalogueRecord],
      placement: EventMerge.Placement
  ):
    def names: Vector[Event.Names] =
      records.toVector
        .flatMap(record => Event.Label.rawOf(record.label) +: record.names.map(name => Event.Names.rawOf(name)))
        .map(_.trim)
        .filter(_.nonEmpty)
        .distinct
        .map(Event.Names.lifted)

    def wikidata: Option[Event.Wikidata] = records.toVector.flatMap(_.wikidata).headOption

  enum Step derives CanEqual:
    case Insert(record: Event.CatalogueRecord)
    case Refresh(owner: Event.CatalogueRecord)
    case Fill

  def groups(placed: Vector[(Event.CatalogueRecord, EventMerge.Placement)]): Vector[Group] =
    placed
      .groupBy(_._2.eventId)
      .toVector
      .sortBy((id, _) => Event.Id.rawOf(id))
      .flatMap { (id: Event.Id, rows: Vector[(Event.CatalogueRecord, EventMerge.Placement)]) =>
        val records: List[Event.CatalogueRecord] = rows.map(_._1).sortBy(_.key).toList
        val placement: Option[EventMerge.Placement] = rows.headOption.map(_._2)
        NonEmptyVector.from(records).zip(placement).map((found, first) => Group(id, found, first))
      }

  def step(group: Group, target: Option[Target]): Step =
    def ownerIn(catalogue: Event.Catalogue, stored: Vector[Event.CatalogueRecord.Key]): Option[Event.CatalogueRecord] =
      Event.CatalogueRecord
        .owner(group.eventId, catalogue, stored ++ group.records.toVector.map(_.key))
        .flatMap(key => group.records.toVector.find(_.key == key))
    def refreshOrFill(found: Target): Step =
      found.catalogue.flatMap(ownerIn(_, found.keys)).fold(Step.Fill)(Step.Refresh(_))
    group.placement match
      case EventMerge.Placement.New(_, _) =>
        target match
          case None =>
            Step.Insert(group.records.toVector.find(_.eventId == group.eventId).getOrElse(group.records.head))
          case Some(found) => refreshOrFill(found)
      case EventMerge.Placement.Existing(_, _) => target.fold(Step.Fill)(refreshOrFill)

  final case class Refreshed(
      label: Event.Label,
      kind: Event.Kind,
      timeSpan: Event.TimeSpan,
      central: Option[Event.Central],
      plusMinus: Option[Event.PlusMinus],
      datingMethod: Option[Event.DatingMethod],
      historicity: Event.Historicity,
      description: Option[Event.Description],
      geometry: Option[Event.Geometry]
  )

  object Refreshed:
    def of(
        record: Event.CatalogueRecord,
        kept: Vector[Event.Correction.Value],
        codec: Event.Geometry.Codec
    ): Refreshed =
      val spanKept = kept.collectFirst { case Event.Correction.Value.TimeSpan(span) => span }
      Refreshed(
        label = kept.collectFirst { case Event.Correction.Value.Label(value) => value }.getOrElse(record.label),
        kind = kept
          .collectFirst { case Event.Correction.Value.Kind(value) => value }
          .getOrElse(EventTaxonomy.canonical(record.kind)),
        timeSpan = spanKept.getOrElse(record.timeSpan),
        central = if spanKept.isDefined then None else record.central,
        plusMinus = if spanKept.isDefined then None else record.plusMinus,
        datingMethod = if spanKept.isDefined then None else record.datingMethod,
        historicity =
          kept.collectFirst { case Event.Correction.Value.Historicity(value) => value }.getOrElse(record.historicity),
        description =
          kept.collectFirst { case Event.Correction.Value.Description(value) => value }.getOrElse(record.description),
        geometry = kept
          .collectFirst { case Event.Correction.Value.Geometry(value) => value }
          .getOrElse(record.point.map(codec.point))
      )

  final private case class Tally(created: Count, updated: Count, corrections: Event.Correction.Counts)

  private object Tally:
    def none: Tally = Tally(created = Count.zero, updated = Count.zero, corrections = Event.Correction.Counts.none)

    def inserted: Tally =
      Tally(created = Count.counted(1), updated = Count.zero, corrections = Event.Correction.Counts.none)

    def refreshed(counts: Event.Correction.Counts): Tally =
      Tally(created = Count.zero, updated = Count.counted(1), corrections = counts)

    extension (tally: Tally)
      def plus(other: Tally): Tally =
        Tally(
          created = tally.created.plus(other.created),
          updated = tally.updated.plus(other.updated),
          corrections = tally.corrections.plus(other.corrections)
        )

  trait Repository:
    def stored(using ReadTx): Either[Problems, Vector[EventMerge.Stored]]
    def target(id: Event.Id)(using ReadTx): Either[Problems, Option[Target]]
    def correctionsOf(id: Event.Id)(using ReadTx): Either[Problems, Vector[Event.Correction]]
    def insert(
        id: Event.Id,
        record: Event.CatalogueRecord,
        names: Vector[Event.Names],
        wikidata: Option[Event.Wikidata],
        at: Event.CreatedAt
    )(using WriteTx, Creator): Either[Problems, Unit]
    def refresh(
        id: Event.Id,
        refreshed: Refreshed,
        names: Vector[Event.Names],
        wikidata: Option[Event.Wikidata]
    )(using WriteTx): Either[Problems, Unit]
    def fill(id: Event.Id, names: Vector[Event.Names], wikidata: Option[Event.Wikidata])(using
        WriteTx
    ): Either[Problems, Unit]
    def checked(corrections: Vector[Event.Correction])(using WriteTx): Either[Problems, Unit]
    def upsert(id: Event.Id, record: Event.CatalogueRecord)(using WriteTx): Either[Problems, Unit]
    def markPart(read: PartRead)(using WriteTx): Either[Problems, Unit]
    def records(provider: Option[Event.Catalogue])(using ReadTx): Either[Problems, Records]
    def storedKinds(provider: Event.Catalogue)(using
        ReadTx
    ): Either[Problems, Map[Event.CatalogueRecord.Key, Event.Kind]]
    def partsDone(provider: Event.Catalogue)(using ReadTx): Either[Problems, Set[Part]]
    def clearParts(provider: Event.Catalogue)(using WriteTx): Either[Problems, Unit]

  def apply(
      transactor: Transactor,
      repository: Repository,
      geometry: Event.Geometry.Codec,
      clock: Clock
  ): EventImportService =
    Implementation(transactor = transactor, repository = repository, geometry = geometry, clock = clock)

  final private class Implementation(
      transactor: Transactor,
      repository: Repository,
      geometry: Event.Geometry.Codec,
      clock: Clock
  ) extends EventImportService:
    def stored(using grant: Granted.CatalogueRead): Either[Problems, Vector[EventMerge.Stored]] =
      transactor.read(repository.stored)

    private def written(group: Group)(using WriteTx, Creator): Either[Problems, Tally] =
      for
        target <- repository.target(group.eventId)
        tally <- step(group, target) match
          case Step.Insert(record) =>
            repository
              .insert(group.eventId, record, group.names, group.wikidata, EventService.createdAt(clock))
              .map(_ => Tally.inserted)
          case Step.Fill           => repository.fill(group.eventId, group.names, group.wikidata).map(_ => Tally.none)
          case Step.Refresh(owner) =>
            for
              corrections <- repository.correctionsOf(group.eventId)
              applied <- Event.Correction.applied(
                corrections,
                Event.Correction.Value.upstreamOf(owner, geometry),
                EventService.checkedAt(clock),
                geometry
              )
              _ <- repository.checked(applied.reconciled.map(_.correction))
              _ <- repository.refresh(
                group.eventId,
                Refreshed.of(owner, applied.kept, geometry),
                group.names,
                group.wikidata
              )
            yield Tally.refreshed(applied.counts)
        _ <- upserted(group.eventId, group.records.toList)
      yield tally

    @tailrec
    private def upserted(id: Event.Id, rest: List[Event.CatalogueRecord])(using WriteTx): Either[Problems, Unit] =
      rest match
        case Nil            => Right(())
        case record :: tail =>
          repository.upsert(id, record) match
            case Left(problems) => Left(problems)
            case Right(())      => upserted(id, tail)

    @tailrec
    private def all(rest: List[Group], done: Tally)(using WriteTx, Creator): Either[Problems, Tally] =
      rest match
        case Nil           => Right(done)
        case group :: tail =>
          written(group) match
            case Left(problems) => Left(problems)
            case Right(tally)   => all(tail, done.plus(tally))

    def save(
        placed: Vector[(Event.CatalogueRecord, EventMerge.Placement)],
        read: Option[PartRead]
    )(using creator: Creator)(using grant: Granted.CatalogueWrite): Either[Problems, Saved] =
      transactor.write(
        for
          tally <- all(groups(placed).toList, Tally.none)
          _ <- read.fold[Either[Problems, Unit]](Right(()))(repository.markPart)
        yield Saved(
          created = tally.created,
          updated = tally.updated,
          rows = Count.counted(placed.size),
          corrections = tally.corrections
        )
      )

    def records(provider: Option[Event.Catalogue])(using grant: Granted.CatalogueRead): Either[Problems, Records] =
      transactor.read(repository.records(provider))

    def storedKinds(provider: Event.Catalogue)(using
        grant: Granted.CatalogueRead
    ): Either[Problems, Map[Event.CatalogueRecord.Key, Event.Kind]] =
      transactor.read(repository.storedKinds(provider))

    def partsDone(provider: Event.Catalogue)(using grant: Granted.CatalogueRead): Either[Problems, Set[Part]] =
      transactor.read(repository.partsDone(provider))

    def clearParts(provider: Event.Catalogue)(using
        creator: Creator
    )(using grant: Granted.CatalogueWrite): Either[Problems, Unit] =
      transactor.write(repository.clearParts(provider))

  final class InMemory(
      state: SharedState[CatalogueState],
      geometry: Event.Geometry.Codec,
      clock: Clock,
      ids: IdSource,
      catalogues: Vector[Event.CatalogueInfo],
      exchange: Option[Carried.Site] = None
  ) extends EventImportService:
    def stored(using grant: Granted.CatalogueRead): Either[Problems, Vector[EventMerge.Stored]] = {
      val s = state.get()
      @tailrec
      def loop(rest: List[Event], done: Vector[EventMerge.Stored]): Either[Problems, Vector[EventMerge.Stored]] =
        rest match
          case Nil           => Right(done)
          case event :: tail =>
            storedOf(s, event) match
              case Left(problems) => Left(problems)
              case Right(found)   => loop(tail, done :+ found)
      loop(s.events.values.toList.sortBy(event => Event.Id.rawOf(event.id)), Vector.empty)
    }

    private def storedOf(s: CatalogueState, event: Event): Either[Problems, EventMerge.Stored] =
      val document = event.geometry.orElse(
        event.placeId.flatMap(s.places.get).flatMap(_.geometry).map(place => Event.Geometry.lift.carried(place))
      )
      document
        .fold[Either[Problems, Option[Event.Geometry.Shape]]](Right(None))(found => geometry.parse(found).map(Some(_)))
        .map(shape =>
          EventMerge.Stored(
            id = event.id,
            kind = event.kind,
            timeSpan = event.timeSpan,
            point = shape.flatMap(_.anchor),
            wikidata = event.wikidata,
            keys = s.catalogueRecords.getOrElse(event.id, Vector.empty).map(_.key).toSet
          )
        )

    private def targetIn(s: CatalogueState, id: Event.Id): Option[Target] =
      s.events.get(id).map(event => Target(event.catalogue, s.catalogueRecords.getOrElse(id, Vector.empty).map(_.key)))

    private def mergedNames(names: Vector[Event.Names], more: Vector[Event.Names]): Vector[Event.Names] =
      (names ++ more).distinct.sortBy(Event.Names.rawOf)

    private def filled(s: CatalogueState, group: Group): CatalogueState =
      s.modify(_.events)
        .using(
          _.updatedWith(group.eventId)(
            _.map(event =>
              event
                .modify(_.wikidata)
                .using(_.orElse(group.wikidata))
                .modify(_.names)
                .using(names => mergedNames(names = names, more = group.names))
            )
          )
        )

    private def inserted(s: CatalogueState, group: Group, record: Event.CatalogueRecord, uid: EntityId[Record])(using
        creator: Creator
    ): CatalogueState =
      val event = Event(
        id = group.eventId,
        label = record.label,
        kind = EventTaxonomy.canonical(record.kind),
        timeSpan = record.timeSpan,
        historicity = record.historicity,
        placeId = None,
        parentId = None,
        description = record.description,
        citekey = None,
        scale = Event.Scale.Local,
        scaleStated = Event.ScaleStated.Inferred,
        tier = Event.Tier.Catalogue,
        precision = Event.Precision.Undated,
        central = record.central,
        plusMinus = record.plusMinus,
        datingMethod = record.datingMethod,
        names = group.names,
        catalogue = Some(record.provider),
        wikidata = group.wikidata,
        geometry = record.point.map(geometry.point),
        creator = Some(creator),
        createdAt = Some(EventService.createdAt(clock))
      )
      val added =
        s.modify(_.events)
          .using(_.updated(group.eventId, event))
          .modify(_.eventUids)
          .using(_.updated(group.eventId, uid))
          .modify(_.eventMarks)
          .using(marks =>
            exchange.fold(marks)(site =>
              marks.updated(group.eventId, Carried.Mark(uid, site.origin, Bundle.Time.now(site.clock), creator))
            )
          )
      EventService.settled(added, group.eventId)

    private def refreshed(
        s: CatalogueState,
        group: Group,
        owner: Event.CatalogueRecord
    ): Either[Problems, (CatalogueState, Event.Correction.Counts)] =
      val target = Event.Correction.TargetId.of(group.eventId)
      val own = s.corrections.filter(c => c.targetKind == Event.Correction.TargetKind.Event && c.targetId == target)
      Event.Correction
        .applied(own, Event.Correction.Value.upstreamOf(owner, geometry), EventService.checkedAt(clock), geometry)
        .map { applied =>
          val checked = applied.reconciled.map(_.correction)
          val values = Refreshed.of(owner, applied.kept, geometry)
          val after = s
            .modify(_.corrections)
            .using(_.map(c => checked.find(_.id == c.id).getOrElse(c)))
            .modify(_.correctionTimes)
            .using(times =>
              checked.foldLeft(times)((kept, correction) => kept.updated(correction.id, Bundle.Time.now(clock)))
            )
            .modify(_.events)
            .using(
              _.updatedWith(group.eventId)(
                _.map(event =>
                  event
                    .modify(_.label)
                    .setTo(values.label)
                    .modify(_.kind)
                    .setTo(values.kind)
                    .modify(_.timeSpan)
                    .setTo(values.timeSpan)
                    .modify(_.central)
                    .setTo(values.central)
                    .modify(_.plusMinus)
                    .setTo(values.plusMinus)
                    .modify(_.datingMethod)
                    .setTo(values.datingMethod)
                    .modify(_.historicity)
                    .setTo(values.historicity)
                    .modify(_.description)
                    .setTo(values.description)
                    .modify(_.geometry)
                    .setTo(values.geometry)
                    .modify(_.wikidata)
                    .using(_.orElse(group.wikidata))
                    .modify(_.names)
                    .using(names => mergedNames(names = names, more = group.names))
                )
              )
            )
          (EventService.settled(after, group.eventId), applied.counts)
        }

    private def upserted(s: CatalogueState, id: Event.Id, record: Event.CatalogueRecord): CatalogueState =
      val info = catalogues.find(c => Event.CatalogueInfo.Id.rawOf(c.id) == Event.Catalogue.rawOf(record.provider))
      val reference = Event.CatalogueRef(
        provider = record.provider,
        providerId = Event.CatalogueRef.ProviderId.lift.carried(record.providerId),
        url = record.url.map(url => Event.CatalogueRef.Url.lift.carried(url)),
        title = info
          .map(found => Event.CatalogueRef.Title.lift.carried(found.title))
          .getOrElse(Event.CatalogueRef.Title.lift.carried(record.provider)),
        licence = info
          .map(found => Event.CatalogueRef.Licence.lift.carried(found.licence))
          .getOrElse(Event.CatalogueRef.Licence.unregistered),
        citation = info
          .map(found => Event.CatalogueRef.Citation.lift.carried(found.citation))
          .getOrElse(Event.CatalogueRef.Citation.unregistered(record.provider)),
        vei = record.vei.map(vei => Event.CatalogueRef.Vei.lift.carried(vei)),
        magnitude = record.magnitude.map(magnitude => Event.CatalogueRef.Magnitude.lift.carried(magnitude)),
        deaths = record.deaths.map(deaths => Event.CatalogueRef.Deaths.lift.carried(deaths)),
        retrievedAt = Some(EventService.retrievedAt(clock))
      )
      def sameKey(other: Event.CatalogueRef): Boolean =
        other.provider == record.provider && Event.CatalogueRef.ProviderId.rawOf(other.providerId) ==
          Event.CatalogueRecord.ProviderId.rawOf(record.providerId)
      val records: Map[Event.Id, Vector[Event.CatalogueRecord]] =
        s.catalogueRecords
          .map((event: Event.Id, found: Vector[Event.CatalogueRecord]) => event -> found.filterNot(_.key == record.key))
          .filter((_: Event.Id, found: Vector[Event.CatalogueRecord]) => found.nonEmpty)
      val references: Map[Event.Id, Vector[Event.CatalogueRef]] =
        s.catalogueRefs
          .map((event: Event.Id, found: Vector[Event.CatalogueRef]) => event -> found.filterNot(sameKey))
          .filter((_: Event.Id, found: Vector[Event.CatalogueRef]) => found.nonEmpty)
      s.modify(_.catalogueRecords)
        .setTo(records.updated(id, records.getOrElse(id, Vector.empty) :+ record))
        .modify(_.catalogueTimes)
        .using(_.updated(record.key, Bundle.Time.now(clock)))
        .modify(_.catalogueRefs)
        .setTo(references.updated(id, references.getOrElse(id, Vector.empty) :+ reference))

    private def writtenIn(s: CatalogueState, group: Group, uid: EntityId[Record])(using
        Creator
    ): Either[Problems, (CatalogueState, Tally)] =
      val stepped: Either[Problems, (CatalogueState, Tally)] = step(group, targetIn(s, group.eventId)) match
        case Step.Insert(record) => Right((inserted(s, group, record, uid), Tally.inserted))
        case Step.Fill           => Right((filled(s, group), Tally.none))
        case Step.Refresh(owner) => refreshed(s, group, owner).map((after, counts) => (after, Tally.refreshed(counts)))
      @tailrec
      def kept(rest: List[Event.CatalogueRecord], written: CatalogueState): CatalogueState =
        rest match
          case Nil            => written
          case record :: tail => kept(tail, upserted(written, group.eventId, record))
      stepped.map((after, tally) => (kept(group.records.toList, after), tally))

    @tailrec
    private def allIn(s: CatalogueState, rest: List[(Group, EntityId[Record])], done: Tally)(using
        Creator
    ): Either[Problems, (CatalogueState, Tally)] =
      rest match
        case Nil                  => Right((s, done))
        case (group, uid) :: tail =>
          writtenIn(s, group, uid) match
            case Left(problems)        => Left(problems)
            case Right((after, tally)) => allIn(after, tail, done.plus(tally))

    private def marked(s: CatalogueState, read: PartRead): CatalogueState =
      s.modify(_.importParts)
        .using(parts =>
          parts.updated(read.provider, parts.getOrElse(read.provider, Map.empty).updated(read.part, read.records))
        )

    def save(
        placed: Vector[(Event.CatalogueRecord, EventMerge.Placement)],
        read: Option[PartRead]
    )(using creator: Creator)(using grant: Granted.CatalogueWrite): Either[Problems, Saved] =
      state.joined {
        val uidOf = groups(placed).map(group => (group, ids.next[Record]())).toList
        CatalogueState.changed(state) { s =>
          allIn(s, uidOf, Tally.none).map((after, tally) =>
            (
              read.fold(after)(marked(after, _)),
              Saved(
                created = tally.created,
                updated = tally.updated,
                rows = Count.counted(placed.size),
                corrections = tally.corrections
              )
            )
          )
        }
      }

    def records(provider: Option[Event.Catalogue])(using grant: Granted.CatalogueRead): Either[Problems, Records] = {
      val s = state.get()
      val rows = s.catalogueRecords.toVector
        .flatMap((id: Event.Id, records: Vector[Event.CatalogueRecord]) =>
          s.events.get(id).toVector.flatMap(event => records.map(record => Records.Row(id, event.kind, record)))
        )
        .filter(row => provider.forall(_ == row.record.provider))
        .sortBy(_.record.key)
      Right(Records(rows, Count.zero))
    }

    def storedKinds(provider: Event.Catalogue)(using
        grant: Granted.CatalogueRead
    ): Either[Problems, Map[Event.CatalogueRecord.Key, Event.Kind]] =
      Right(
        state
          .get()
          .catalogueRecords
          .values
          .flatten
          .filter(_.provider == provider)
          .map(record => record.key -> EventTaxonomy.canonical(record.kind))
          .toMap
      )

    def partsDone(provider: Event.Catalogue)(using grant: Granted.CatalogueRead): Either[Problems, Set[Part]] =
      Right(state.get().importParts.getOrElse(provider, Map.empty).keySet)

    def clearParts(provider: Event.Catalogue)(using
        creator: Creator
    )(using grant: Granted.CatalogueWrite): Either[Problems, Unit] =
      state.joined {
        CatalogueState.changed(state)(s => Right((s.modify(_.importParts).using(_ - provider), ())))
      }
