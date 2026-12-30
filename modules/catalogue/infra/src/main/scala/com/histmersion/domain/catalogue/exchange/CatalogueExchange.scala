package com.histmersion
package domain.catalogue.exchange

import domain.catalogue.data.CatalogueProtocol
import domain.catalogue.events.{Event, EventExchange}
import domain.catalogue.evidence.{Attestation, AttestationExchange}
import domain.catalogue.periods.{Dataset, PeriodExchange, StoredPeriod}
import domain.catalogue.places.{Place, PlaceExchange}
import domain.catalogue.stored.exchange.{AttestationLine, CatalogueLine, EventLine, PeriodLine, PlaceLine}
import domain.kernel.database.{ReadTx, Transactor}
import domain.kernel.entity.Id
import domain.kernel.problem.Problems
import kernel.Newtype
import util.data.exchange.{Bundle, Carried, Entry, Kind, MergePlanner, PlanMerge, PlanRules, PlanRun}
import util.data.registry.Contribution
import util.database.SharedTransactor
import util.identity.Record
import util.nonempty.NonEmptyVector

import com.github.plokhotnyuk.jsoniter_scala.core.{readFromString, writeToString, JsonReaderException}
import io.github.iltotore.iron.constraint.any.Pure

import java.nio.charset.StandardCharsets.UTF_8
import java.security.MessageDigest
import java.util.UUID

import scala.util.Try

final class CatalogueExchange(
    reader: CatalogueExchange.Reader,
    places: PlaceExchange,
    periods: PeriodExchange,
    events: EventExchange,
    attestations: AttestationExchange,
    auxiliary: CatalogueAuxiliary,
    references: CatalogueReferences,
    pageSize: Bundle.PageSize,
    codec: Bundle.Codec
) extends Carried.Planned:
  import CatalogueExchange.Text

  def owner: Contribution.Owner = CatalogueProtocol.contribution.owner
  def entries: Vector[Entry] = CatalogueProtocol.contribution.carried

  def detached(request: MergePlanner.Request): Either[Problems, PlanRules.Detached] = reader.snapshot {
    val captured = entries.foldLeft[Either[Problems, Vector[PlanMerge.Entry]]](Right(Vector.empty)) { (done, entry) =>
      done.flatMap { previous =>
        var after = Option.empty[Bundle.Cursor]
        var ended = false
        var found: Vector[PlanMerge.Entry] = previous
        var result: Either[Problems, Unit] = Right(())
        while !ended && result.isRight do
          result = page(entry.name, Bundle.Scope(None), after, pageSize).map { next =>
            found ++= next.rows.map(row => PlanMerge.Entry(entry.name, row.payload))
            after = next.next
            ended = after.isEmpty
          }
        result.map(_ => found)
      }
    }
    val offered = request.entries
      .filter(_.name == Kind.Place.entry)
      .flatMap(row =>
        try Vector(readFromString[PlaceLine](Text.raw(row.payload)))
        catch case _: JsonReaderException => Vector.empty
      )
    for
      rows <- captured
      knownPlaces <- places.named(offered.map(_.id).toSet, offered.map(line => line.kind -> line.label).toSet)
      seeded <- places.seed
      knownPeriods <- periods.candidates
    yield CatalogueExchange.Snapshot(
      rows,
      knownPlaces,
      knownPeriods,
      Some(CatalogueExchange.reference(seeded, knownPeriods))
    )
  }

  def materialized(request: MergePlanner.Request, detached: PlanRules.Detached): Either[Problems, PlanRun] =
    detached match
      case captured: CatalogueExchange.Snapshot => CatalogueExchange.planned(request, captured, codec)
      case _                                    => refused(Bundle.Refused.ConcurrentSnapshot)

  def metadata(scope: Bundle.Scope): Either[Problems, Carried.Metadata] =
    clocked(scope).flatMap { latest =>
      reader.snapshot {
        for
          seededPlaces <- places.seed
          knownPeriods <- periods.candidates
        yield Carried.Metadata(latest, Some(CatalogueExchange.reference(seededPlaces, knownPeriods)))
      }
    }

  override def recheck(scope: Bundle.Scope, expected: Carried.Metadata): Either[Problems, Carried.Metadata] =
    val _ = scope
    Right(expected)

  private def clocked(scope: Bundle.Scope): Either[Problems, Option[Bundle.Time]] =
    var latest = Option.empty[Bundle.Time]
    entries
      .foldLeft[Either[Problems, Unit]](Right(())) { (done, entry) =>
        done.flatMap { _ =>
          var after = Option.empty[Bundle.Cursor]
          var ended = false
          var result: Either[Problems, Unit] = Right(())
          while !ended && result.isRight do
            result = page(entry.name, scope, after, pageSize).map { found =>
              found.rows.foreach { row =>
                latest =
                  (latest.toVector ++ readFromString[CatalogueLine.Clock](Text.raw(row.payload)).latest).maxOption
              }
              after = found.next
              ended = found.next.isEmpty
            }
          result
        }
      }
      .map(_ => latest)

  def page(
      entry: Entry.Name,
      scope: Bundle.Scope,
      after: Option[Bundle.Cursor],
      size: Bundle.PageSize
  ): Either[Problems, Bundle.Page] =
    if Set(Kind.Place.entry, Kind.Period.entry, Kind.Event.entry, Kind.Attestation.entry)(entry) then
      Text.uid(after).flatMap { cursor =>
        reader.snapshot {
          val found = if entry == Kind.Place.entry then
            places
              .records(scope, cursor, size)
              .flatMap(values =>
                traverse(values)(value =>
                  PlaceLine.of(value).map(line => row(Text.cursor(value.mark.uid), Text.payload(writeToString(line))))
                )
              )
          else if entry == Kind.Period.entry then
            periods
              .records(scope, cursor, size)
              .flatMap(values =>
                traverse(values)(value =>
                  PeriodLine.of(value).map(line => row(Text.cursor(line.uid), Text.payload(writeToString(line))))
                )
              )
          else if entry == Kind.Event.entry then
            events
              .records(scope, cursor, size)
              .flatMap(values =>
                traverse(values) { value =>
                  val keys =
                    value.event.citekey.toSet ++ value.datings.map(_.citekey) ++ value.edges.map(_._1.citekey) ++
                      value.participants.flatMap(_.citekey)
                  for
                    known <- sourceUids(keys)
                    line <- EventLine.of(value, known)
                  yield row(Text.cursor(value.mark.uid), Text.payload(writeToString(line)))
                }
              )
          else
            attestations
              .records(scope, cursor, size)
              .flatMap(values =>
                traverse(values) { value =>
                  for
                    source <- references.source(value.attestation.citekey).flatMap(_.toRight(invalid(entry)))
                    target <- value.attestation.targetType match
                      case Attestation.TargetType.Event => events.uid(Event.Id.lift.carried(value.attestation.targetId))
                      case Attestation.TargetType.Finding =>
                        references.finding(value.attestation.citekey, value.attestation.targetId)
                      case Attestation.TargetType.Place | Attestation.TargetType.EventDating |
                          Attestation.TargetType.Edge =>
                        Right(None)
                  yield row(
                    Text.cursor(value.mark.uid),
                    Text.payload(writeToString(AttestationLine.of(value, source, target)))
                  )
                }
              )
          found.map(rows => paged(rows, size))
        }
      }
    else
      reader.snapshot(auxiliaryRows(entry, scope)).flatMap { rows =>
        if after.exists(cursor => !rows.exists(_.cursor == cursor)) then refused(Bundle.Refused.InvalidPage)
        else
          val selected =
            Bundle.PageSize.first(size, rows.filter(value => after.forall(Bundle.Cursor.codepoint.lt(_, value.cursor))))
          Right(paged(selected, size))
      }

  private def auxiliaryRows(entry: Entry.Name, scope: Bundle.Scope)(using
      ReadTx
  ): Either[Problems, Vector[Bundle.Row]] =
    if entry == Entry.Name("entities/place-aliases.ndjson") then
      auxiliary
        .placeAliases(scope)
        .map(
          _.map(value =>
            row(
              Bundle.Cursor.lift.carried(value.value.alias),
              Text.payload(writeToString(CatalogueLine.placeAlias(value)))
            )
          )
        )
    else if entry == Entry.Name("entities/event-aliases.ndjson") then
      auxiliary
        .eventAliases(scope)
        .map(
          _.map(value =>
            row(Bundle.Cursor.lift.carried(value.alias), Text.payload(writeToString(CatalogueLine.eventAlias(value))))
          )
        )
    else if entry == Entry.Name("entities/site-types.ndjson") then
      auxiliary
        .siteTypes(scope)
        .map(
          _.map(value =>
            row(Bundle.Cursor.lift.carried(value.placeId), Text.payload(writeToString(CatalogueLine.siteType(value))))
          )
        )
    else if entry == Entry.Name("entities/event-catalogue.ndjson") then
      auxiliary
        .catalogues(scope)
        .map(_.map { value =>
          val line = CatalogueLine.catalogue(value)
          row(
            Text.parts(
              Vector(value.eventUid.toString, Text.rawKey(value.record.provider), Text.rawKey(value.record.providerId))
            ),
            Text.payload(writeToString(line))
          )
        })
    else if entry == Entry.Name("entities/corrections.ndjson") then
      auxiliary
        .corrections(scope)
        .flatMap(values =>
          traverse(values) { value =>
            CatalogueLine
              .correction(value)
              .map(line =>
                row(
                  Text.parts(Vector(Text.rawKey(line.targetKind), Text.rawKey(line.targetId), Text.rawKey(line.field))),
                  Text.payload(writeToString(line))
                )
              )
          }
        )
    else if entry == Entry.Name("entities/event-candidates.ndjson") then
      auxiliary
        .candidates(scope)
        .flatMap(values =>
          references.sourceUids(values.map(_.value.citekey).toSet).flatMap { uids =>
            traverse(values) { value =>
              uids.get(value.value.citekey).toRight(invalid(entry)).map { source =>
                row(
                  Text.parts(Vector(value.eventUid.toString, source.toString)),
                  Text.payload(writeToString(CatalogueLine.candidate(value, source)))
                )
              }
            }
          }
        )
        .map(_.sortBy(_.cursor)(using Bundle.Cursor.codepoint))
    else if entry == Entry.Name("entities/event-checks.ndjson") then
      auxiliary
        .checks(scope)
        .map(_.map(value => row(Text.cursor(value.eventUid), Text.payload(writeToString(CatalogueLine.check(value))))))
    else if entry == CatalogueLine.Override.entry then
      auxiliary
        .overrides(scope)
        .flatMap(values =>
          traverse(values)(value =>
            CatalogueLine
              .overridden(value)
              .map(line => row(Bundle.Cursor.lift.carried(value.value.placeId), Text.payload(writeToString(line))))
          )
        )
    else if entry == Entry.Name("entities/place-removals.ndjson") then
      auxiliary
        .removals(scope)
        .map(
          _.map(value =>
            row(Bundle.Cursor.lift.carried(value.placeId), Text.payload(writeToString(CatalogueLine.removal(value))))
          )
        )
    else if entry == Entry.Name("entities/gazetteer-aliases.ndjson") then
      auxiliary
        .gazetteerAliases(scope)
        .map(
          _.map(value =>
            row(
              Bundle.Cursor.lift.carried(value.value.alias),
              Text.payload(writeToString(CatalogueLine.gazetteerAlias(value)))
            )
          )
        )
    else refused(Bundle.Refused.UnexpectedEntry(entry))

  private def sourceUids(keys: Set[Event.Citekey]): Either[Problems, Map[Event.Citekey, Id[Record]]] =
    references.sourceUids(keys)

  def checked(entry: Entry, payload: Bundle.Payload, line: Bundle.File.Lines): Either[Problems, Bundle.References] =
    def refs(uid: Option[Id[Record]], needed: Vector[Id[Record]]): Bundle.References =
      Bundle.References(
        uid.map(Bundle.Uid.lift.carried(_)),
        needed.distinct.map(Bundle.Uid.lift.carried(_)),
        Vector.empty
      )
    try
      if entry.name == Kind.Place.entry then
        val value = readFromString[PlaceLine](Text.raw(payload))
        value.model(line).map(_ => refs(Some(value.uid), Vector.empty))
      else if entry.name == Kind.Period.entry then
        val value = readFromString[PeriodLine](Text.raw(payload))
        value.model(line).map(_ => refs(Some(value.uid), Vector.empty))
      else if entry.name == Kind.Event.entry then
        val value = readFromString[EventLine](Text.raw(payload))
        Right(
          refs(
            Some(value.uid),
            value.parentUid.toVector ++ value.sourceUid ++ value.datings.flatMap(_.sourceUid) ++
              value.edges.flatMap(edge => Vector(edge.dstUid) ++ edge.sourceUid) ++ value.participants.flatMap(
                _.sourceUid
              )
          )
        )
      else if entry.name == Kind.Attestation.entry then
        val value = readFromString[AttestationLine](Text.raw(payload))
        Attestation.TargetType
          .parse(value.targetType)
          .toRight(invalid(entry.name))
          .map(_ => refs(Some(value.uid), Vector(value.sourceUid) ++ value.targetUid))
      else if entry.name == Entry.Name("entities/place-aliases.ndjson") then
        Right(refs(None, Vector(readFromString[CatalogueLine.PlaceAlias](Text.raw(payload)).placeUid)))
      else if entry.name == Entry.Name("entities/event-aliases.ndjson") then
        Right(refs(None, Vector(readFromString[CatalogueLine.EventAlias](Text.raw(payload)).eventUid)))
      else if entry.name == Entry.Name("entities/site-types.ndjson") then
        val _ = readFromString[CatalogueLine.SiteType](Text.raw(payload))
        Right(refs(None, Vector.empty))
      else if entry.name == Entry.Name("entities/event-catalogue.ndjson") then
        Right(refs(None, Vector(readFromString[CatalogueLine.Catalogue](Text.raw(payload)).eventUid)))
      else if entry.name == Entry.Name("entities/corrections.ndjson") then
        Right(refs(None, readFromString[CatalogueLine.Correction](Text.raw(payload)).eventUid.toVector))
      else if entry.name == Entry.Name("entities/event-candidates.ndjson") then
        val value = readFromString[CatalogueLine.Candidate](Text.raw(payload))
        Right(refs(None, Vector(value.eventUid, value.sourceUid)))
      else if entry.name == Entry.Name("entities/event-checks.ndjson") then
        Right(refs(None, Vector(readFromString[CatalogueLine.Check](Text.raw(payload)).eventUid)))
      else if entry.name == CatalogueLine.Override.entry then
        readFromString[CatalogueLine.Override](Text.raw(payload)).model(line).map(_ => refs(None, Vector.empty))
      else if entry.name == Entry.Name("entities/place-removals.ndjson") then
        val _ = readFromString[CatalogueLine.Removal](Text.raw(payload))
        Right(refs(None, Vector.empty))
      else if entry.name == Entry.Name("entities/gazetteer-aliases.ndjson") then
        val _ = readFromString[CatalogueLine.GazetteerAlias](Text.raw(payload))
        Right(refs(None, Vector.empty))
      else refused(Bundle.Refused.UnexpectedEntry(entry.name))
    catch case _: JsonReaderException => refused(Bundle.Refused.InvalidRecord(entry.name, line))

  def blob[A](blob: Bundle.Blob)(work: (Bundle.Input^ -> Either[Problems, A])^): Either[Problems, Option[A]] =
    val _ = (blob, work)
    Right(None)

  private def row(cursor: Bundle.Cursor, payload: Bundle.Payload): Bundle.Row =
    Bundle.Row(cursor, payload, Vector.empty)
  private def paged(rows: Vector[Bundle.Row], size: Bundle.PageSize): Bundle.Page =
    Bundle.Page(
      rows,
      Option.when(Bundle.PageSize.first(size, rows).size == Text.size(size) && rows.nonEmpty)(rows.last.cursor)
    )
  private def traverse[A, B](values: Vector[A])(read: A => Either[Problems, B]): Either[Problems, Vector[B]] =
    val found = values.map(read)
    NonEmptyVector.from(found.flatMap(_.left.toOption.toVector.flatMap(_.toVector))).toLeft(found.flatMap(_.toOption))
  private def invalid(entry: Entry.Name): Problems =
    NonEmptyVector.one(Bundle.Refused.InvalidRecord(entry, Bundle.File.Lines(1)))
  private def refused[A](problem: Bundle.Refused): Either[Problems, A] = Left(NonEmptyVector.one(problem))

object CatalogueExchange:
  final case class Snapshot(
      entries: Vector[PlanMerge.Entry],
      places: Vector[Place],
      periods: Vector[StoredPeriod],
      reference: Option[Bundle.Reference] = None
  ) extends PlanRules.Detached

  def planned(request: MergePlanner.Request, snapshot: Snapshot, codec: Bundle.Codec): Either[Problems, PlanRun] =
    CataloguePlanning(snapshot.entries, snapshot.places, snapshot.periods, snapshot.reference)
      .materialized(request, codec)

  private def reference(seeded: PlaceExchange.Seed, periods: Vector[StoredPeriod]): Bundle.Reference =
    def digest(ids: Vector[Bundle.Cursor]): Option[Bundle.Reference.Digest] =
      Option.when(ids.nonEmpty) {
        val text = ids.sorted(using Bundle.Cursor.codepoint).map(Text.rawKey(_)).mkString(",")
        Text.referenceDigest(
          MessageDigest.getInstance("MD5").digest(text.getBytes(UTF_8)).map(byte => f"${byte & 0xff}%02x").mkString
        )
      }
    val periodIds = periods.filter(_.dataset == Dataset.Seed).map(value => Bundle.Cursor.lift.carried(value.period.id))
    Bundle.Reference(
      places = seeded.count,
      placesDigest = seeded.digest,
      periods = ReferenceCount.of(periodIds.size),
      periodsDigest = digest(periodIds)
    )

  trait Reader:
    def snapshot[A](work: ReadTx ?=> Either[Problems, A]): Either[Problems, A]

  final class Database(transactor: Transactor, shared: SharedTransactor) extends Reader:
    def snapshot[A](work: ReadTx ?=> Either[Problems, A]): Either[Problems, A] = shared.readOnly(transactor.read(work))

  final class Memory extends Reader:
    def snapshot[A](work: ReadTx ?=> Either[Problems, A]): Either[Problems, A] = work(using new ReadTx {})

  private object Text extends Newtype[String, Pure]:
    def referenceDigest(value: String): Bundle.Reference.Digest = Bundle.Reference.Digest.lift.carried(carry(value))
    def raw(value: Bundle.Payload): String = unwrap(lift.carried(value))
    def rawKey[A, C](value: A)(using Newtype.Lift[A, String, C]): String = unwrap(lift.carried(value))
    def payload(value: String): Bundle.Payload = Bundle.Payload.lift.carried(carry(value))
    def cursor(value: Id[Record]): Bundle.Cursor = Bundle.Cursor.lift.carried(carry(value.toString))
    def parts(values: Vector[String]): Bundle.Cursor = Bundle.Cursor.lift.carried(carry(values.mkString("\t")))
    def size(value: Bundle.PageSize): Int = PageSize.int(value)
    def uid(after: Option[Bundle.Cursor]): Either[Problems, Option[Id[Record]]] = after match
      case None        => Right(None)
      case Some(value) =>
        Try(UUID.fromString(unwrap(lift.carried(value)))).toOption
          .map(Id.of[Record])
          .map(Some(_))
          .toRight(NonEmptyVector.one(Bundle.Refused.InvalidPage))

  private object ReferenceCount extends Newtype[Int, Pure]:
    def of(value: Int): Bundle.Reference.Count = Bundle.Reference.Count.lift.carried(carry(value))

  private object PageSize extends Newtype[Int, Pure]:
    def int(value: Bundle.PageSize): Int = unwrap(lift.carried(value))
