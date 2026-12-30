package com.histmersion
package domain.catalogue.exchange

import domain.catalogue.data.CatalogueProtocol
import domain.catalogue.events.{Event, EventExchange, EventService}
import domain.catalogue.events.stored.EventCorrectionRow
import domain.catalogue.evidence.{Attestation, AttestationExchange}
import domain.catalogue.periods.{PeriodExchange, StoredPeriod}
import domain.catalogue.places.{Place, PlaceExchange}
import domain.catalogue.stored.{CandidatePassageJson, CatalogueRecordJson}
import domain.catalogue.stored.exchange.{AttestationLine, CatalogueLine, EventLine, PeriodLine, PlaceLine}
import domain.kernel.creator.Creator
import domain.kernel.database.WriteTx
import domain.kernel.entity.Id
import domain.kernel.grant.Granted
import domain.kernel.problem.Problems
import kernel.Newtype
import util.data.exchange.{
  Bundle,
  BundlePlan,
  Carried,
  Entry,
  ImportBindings,
  Kind,
  MergePlanner,
  PlanMerge,
  PlanRelabels
}
import util.data.registry.Contribution
import util.identity.{Alias, IdentityExchange, Record, Tombstone}
import util.nonempty.NonEmptyVector

import com.github.plokhotnyuk.jsoniter_scala.core.{readFromString, writeToString, JsonReaderException, JsonValueCodec}
import hearth.kindlings.jsoniterjson.Json
import hearth.kindlings.jsoniterjson.codec.JsonCodec.jsonValueCodec
import hearth.kindlings.optics.syntax.*
import io.github.iltotore.iron.constraint.any.Pure
import io.scalaland.chimney.dsl.*

import java.time.Instant
import java.time.format.DateTimeParseException

object CatalogueImports:
  trait References:
    def labels(uids: Set[Id[Record]]): Either[Problems, Map[Id[Record], PlanRelabels.Label]]

  final private case class Batch(
      places: Vector[PlaceExchange.Recorded],
      periods: Vector[StoredPeriod],
      events: Vector[EventExchange.Recorded],
      removedEvents: Vector[Tombstone],
      removedPlaces: Vector[Tombstone],
      attestations: Vector[AttestationExchange.Recorded],
      anchored: Vector[(Id[Record], AttestationExchange.Position)],
      unanchored: Vector[Id[Record]],
      auxiliary: Map[Entry.Name, CatalogueAuxiliary.Import],
      omitted: Vector[(Entry.Name, Alias.Removed)],
      at: Bundle.Time
  ) extends ImportBindings.Batch:
    def owner: Contribution.Owner = CatalogueProtocol.contribution.owner
    def entries: Vector[Entry] = CatalogueProtocol.contribution.carried
    def originals: Vector[ImportBindings.Original] = Vector.empty
    def blobs: Set[Bundle.Digest] = Set.empty

  final class Preparation(
      reader: CatalogueExchange.Reader,
      places: PlaceExchange,
      periods: PeriodExchange,
      events: EventExchange,
      references: References,
      site: Carried.Site,
      identity: IdentityExchange
  ) extends ImportBindings.Preparation:
    def prepare(
        plan: MergePlanner.Result,
        creator: Creator,
        blobs: ImportBindings.Blobs^
    ): Either[Problems, ImportBindings.Batch] =
      val _ = creator
      val _ = blobs
      val written = plan.rows
        .filter(row =>
          row.decision == BundlePlan.Decision.Insert ||
            row.decision == BundlePlan.Decision.FastForward
        )
        .map(_.line.uid)
        .toSet
      for
        removedAliases <- identity
          .snapshot(None)
          .map(
            _.removed
              .map(value => PlanRelabels.Label.lift.carried(value.name) -> Bundle.Time.lift.carried(value.deleted))
              .toMap
          )
        removedEvents <- plan.rows
          .filter(row => row.line.kind == Kind.Event && row.decision == BundlePlan.Decision.Delete)
          .foldLeft[Either[Problems, Vector[Tombstone]]](Right(Vector.empty)) { (done, row) =>
            for
              found <- done
              tombstone <- plan.tombstones.find(_.record == row.line.foreign).toRight(invalid(Kind.Event.entry))
            yield found :+ tombstone.modify(_.record).setTo(row.line.uid)
          }
        removedPlaces <- plan.rows
          .filter(row => row.line.kind == Kind.Place && row.decision == BundlePlan.Decision.Delete)
          .foldLeft[Either[Problems, Vector[Tombstone]]](Right(Vector.empty)) { (done, row) =>
            for
              found <- done
              tombstone <- plan.tombstones.find(_.record == row.line.foreign).toRight(invalid(Kind.Place.entry))
            yield found :+ tombstone.modify(_.record).setTo(row.line.uid)
          }
        placeLines <- read[PlaceLine](plan.preview, Kind.Place.entry)
        periodLines <- read[PeriodLine](plan.preview, Kind.Period.entry)
        eventLines <- read[EventLine](plan.preview, Kind.Event.entry)
        attestations <- read[AttestationLine](plan.preview, Kind.Attestation.entry)
        placeAliases <- read[CatalogueLine.PlaceAlias](plan.preview, Entry.Name("entities/place-aliases.ndjson"))
        eventAliases <- read[CatalogueLine.EventAlias](plan.preview, Entry.Name("entities/event-aliases.ndjson"))
        siteTypes <- read[CatalogueLine.SiteType](plan.preview, Entry.Name("entities/site-types.ndjson"))
        catalogues <- read[CatalogueLine.Catalogue](plan.preview, Entry.Name("entities/event-catalogue.ndjson"))
        corrections <- read[CatalogueLine.Correction](plan.preview, Entry.Name("entities/corrections.ndjson"))
        candidates <- read[CatalogueLine.Candidate](plan.preview, Entry.Name("entities/event-candidates.ndjson"))
        checks <- read[CatalogueLine.Check](plan.preview, Entry.Name("entities/event-checks.ndjson"))
        overrides <- read[CatalogueLine.Override](plan.preview, CatalogueLine.Override.entry)
        removals <- read[CatalogueLine.Removal](plan.preview, Entry.Name("entities/place-removals.ndjson"))
        gazetteered <- read[CatalogueLine.GazetteerAlias](
          plan.preview,
          Entry.Name("entities/gazetteer-aliases.ndjson")
        )
        external <- references.labels(
          (eventLines.flatMap(value =>
            value.sourceUid.toVector ++
              value.datings.flatMap(_.sourceUid) ++ value.edges.flatMap(_.sourceUid) ++ value.participants.flatMap(
                _.sourceUid
              )
          ) ++
            attestations.flatMap(value => Vector(value.sourceUid) ++ value.targetUid) ++ candidates.map(
              _.sourceUid
            )).toSet
        )
        labels = external ++ plan.lines.map(line => line.uid -> line.label) ++ plan.rows.map(row =>
          row.line.uid -> row.line.label
        )
        local <- reader.snapshot {
          for
            placeIds <- places.labels((placeLines.map(_.uid) ++ placeAliases.map(_.placeUid)).toSet)
            periodIds <- periods.labels(periodLines.map(_.uid).toSet)
            eventIds <- events.labels(
              (eventLines.map(_.uid) ++ eventLines.flatMap(_.parentUid) ++ eventLines.flatMap(_.edges.map(_.dstUid)) ++
                eventAliases.map(_.eventUid) ++ attestations.flatMap(_.targetUid) ++ candidates.map(_.eventUid) ++
                corrections.flatMap(_.eventUid)).toSet
            )
          yield (placeIds, periodIds, eventIds)
        }
        placeIds = local._1 ++ placeLines.filter(value => written(value.uid)).map(value => value.uid -> value.id)
        eventIds = local._3 ++ eventLines.filter(value => written(value.uid)).map(value => value.uid -> value.id)
        placeRenames = placeLines.flatMap(value => placeIds.get(value.uid).map(value.id -> _)).toMap
        placeRows <- traverse(placeLines.filter(value => written(value.uid)))(_.model(Bundle.File.Lines(1)))
        _ <- held(
          eventLines
            .filter(value => written(value.uid))
            .flatMap(_.placeId)
            .map(id => placeRenames.getOrElse(id, id))
            .toSet --
            placeRows.map(_.place.id)
        )
        periodRows <- traverse(periodLines.filter(value => written(value.uid)))(_.model(Bundle.File.Lines(1)))
        eventRows <- traverse(eventLines.filter(value => written(value.uid))) { value =>
          value.model(eventIds, Bundle.File.Lines(1)).map { snapshot =>
            snapshot.fields
              .modify(_.event.placeId)
              .using(_.map(id => placeRenames.getOrElse(id, id)))
              .modify(_.event.citekey)
              .setTo(value.sourceUid.flatMap(labels.get).map(Event.Citekey.lift.carried(_)).orElse(value.citekey))
              .modify(_.event.createdAt)
              .setTo(Some(EventService.createdAt(site.clock)))
              .modify(_.datings)
              .using(
                _.map(dating =>
                  dating
                    .modify(_.citekey)
                    .setTo(
                      snapshot.datingSources
                        .get(dating.citekey)
                        .flatten
                        .flatMap(labels.get)
                        .map(Event.Citekey.lift.carried(_))
                        .getOrElse(dating.citekey)
                    )
                )
              )
              .modify(_.participants)
              .using(
                _.map(participant =>
                  participant
                    .modify(_.citekey)
                    .setTo(
                      snapshot.participantSources
                        .get(participant.actor -> participant.role)
                        .flatten
                        .flatMap(labels.get)
                        .map(Event.Citekey.lift.carried(_))
                        .orElse(participant.citekey)
                    )
                )
              )
              .modify(_.edges)
              .setTo(snapshot.edges.flatMap { edge =>
                eventIds
                  .get(edge.target)
                  .map(id =>
                    Event.Edge(
                      srcId = value.id,
                      dstId = id,
                      edge.kind,
                      edge.sourceUid.flatMap(labels.get).map(Event.Citekey.lift.carried(_)).getOrElse(edge.citekey),
                      edge.note
                    ) -> edge.target
                  )
              })
          }
        }
        attested <- traverse(attestations.filter(value => written(value.uid))) { value =>
          for
            source <- labels.get(value.sourceUid).toRight(invalid(Kind.Attestation.entry))
            kind <- Attestation.TargetType.parse(value.targetType).toRight(invalid(Kind.Attestation.entry))
            by <- value.creator
              .fold[Option[Creator]](Some(Creator.unrecorded))(_.creator)
              .toRight(invalid(Kind.Attestation.entry))
            created <- Moment.parse(value.createdAt)
          yield
            val target = value.targetUid
              .flatMap(uid =>
                kind match
                  case Attestation.TargetType.Event   => eventIds.get(uid).map(Attestation.TargetId.lift.carried(_))
                  case Attestation.TargetType.Place   => placeIds.get(uid).map(Attestation.TargetId.lift.carried(_))
                  case Attestation.TargetType.Finding => labels.get(uid).map(Attestation.TargetId.lift.carried(_))
                  case Attestation.TargetType.EventDating | Attestation.TargetType.Edge => None
              )
              .getOrElse(value.targetId)
            AttestationExchange.Recorded(
              value
                .into[Attestation]
                .withFieldConst(_.id, Attestation.Id.lifted(0L))
                .withFieldConst(_.citekey, Event.Citekey.lift.carried(source))
                .withFieldConst(_.targetType, kind)
                .withFieldConst(_.targetId, target)
                .transform,
              Carried.Mark(value.uid, value.origin, value.updatedAt, by),
              created
            )
        }
        catalogueRows <- traverse(catalogues) { value =>
          CatalogueRecordJson
            .read(writeToString(value.record))
            .toRight(invalid(Entry.Name("entities/event-catalogue.ndjson")))
            .map(record => CatalogueAuxiliary.Catalogue(value.eventUid, record, value.retrievedAt))
        }
        corrected <- traverse(corrections) { value =>
          val target = value.eventUid
            .flatMap(eventIds.get)
            .map(Event.Correction.TargetId.lift.carried(_))
            .getOrElse(
              Event.Correction.TargetId.lift.carried(
                placeRenames.getOrElse(Place.Id.lift.carried(value.targetId), Place.Id.lift.carried(value.targetId))
              )
            )
          EventCorrectionRow(
            Event.Correction.Id.lifted(0L),
            value.targetKind,
            target,
            value.field,
            value = Text.embedded(value.value),
            upstreamValue = Text.embedded(value.upstreamValue),
            value.status,
            value.upstream,
            value.upstreamNow.map(Text.embedded),
            value.createdAt,
            value.checkedAt,
            None
          ).correction
            .map(CatalogueAuxiliary.Corrected(_, value.eventUid, value.updatedAt))
        }
        proposed <- traverse(candidates) { value =>
          for
            status <- Event.Candidate.Status
              .parse(value.status)
              .toRight(invalid(Entry.Name("entities/event-candidates.ndjson")))
            id <- eventIds.get(value.eventUid).toRight(invalid(Entry.Name("entities/event-candidates.ndjson")))
            source <- labels.get(value.sourceUid).toRight(invalid(Entry.Name("entities/event-candidates.ndjson")))
          yield CatalogueAuxiliary.Candidate(
            value.eventUid,
            Event.Candidate(
              id,
              Event.Citekey.lift.carried(source),
              value.score,
              status,
              value.findings,
              CandidatePassageJson.read(writeToString(value.passages)),
              value.reasons,
              None
            ),
            value.computedAt
          )
        }
        overridden <- traverse(overrides)(value =>
          value
            .model(Bundle.File.Lines(1))
            .map(_.modify(_.value.placeId).using(id => placeRenames.getOrElse(id, id)))
        )
      yield Batch(
        placeRows,
        periodRows,
        eventRows,
        removedEvents = removedEvents,
        removedPlaces = removedPlaces,
        attested,
        anchored = plan.merge.effects.anchors
          .filter(_.action == PlanMerge.AnchorAction.Keep)
          .map(fix =>
            fix.uid -> AttestationExchange.Position(
              charStart = fix.anchor.map(value => Attestation.CharStart.lift.carried(value.start)),
              charEnd = fix.anchor.map(value => Attestation.CharEnd.lift.carried(value.end)),
              chunkOrd = fix.chunk.map(Attestation.ChunkOrd.lift.carried(_))
            )
          ),
        unanchored = plan.merge.effects.anchors.filter(_.action == PlanMerge.AnchorAction.Drop).map(_.uid),
        Map(
          Entry.Name("entities/place-aliases.ndjson") -> CatalogueAuxiliary.Import(placeAliases =
            placeAliases
              .filterNot(value => plan.skippedAliases(PlanRelabels.Label.lift.carried(value.alias)))
              .filter(value =>
                removedAliases
                  .get(PlanRelabels.Label.lift.carried(value.alias))
                  .forall(deleted => Bundle.Time.newer(value, value.createdAt, Some(deleted)).nonEmpty)
              )
              .flatMap(value =>
                placeIds
                  .get(value.placeUid)
                  .map(id =>
                    CatalogueAuxiliary.PlaceAlias(Place.Alias(value.alias, id), value.placeUid, value.createdAt)
                  )
              )
          ),
          Entry.Name("entities/event-aliases.ndjson") -> CatalogueAuxiliary.Import(eventAliases =
            eventAliases
              .filterNot(value => plan.skippedAliases(PlanRelabels.Label.lift.carried(value.alias)))
              .filter(value =>
                removedAliases
                  .get(PlanRelabels.Label.lift.carried(value.alias))
                  .forall(deleted => Bundle.Time.newer(value, value.createdAt, Some(deleted)).nonEmpty)
              )
              .map(value => CatalogueAuxiliary.EventAlias(value.alias, value.eventUid, value.createdAt))
          ),
          Entry.Name("entities/site-types.ndjson") -> CatalogueAuxiliary.Import(siteTypes =
            siteTypes.map(value =>
              CatalogueAuxiliary
                .SiteType(placeRenames.getOrElse(value.placeId, value.placeId), value.value, value.checkedAt)
            )
          ),
          Entry.Name("entities/event-catalogue.ndjson") -> CatalogueAuxiliary.Import(catalogues = catalogueRows),
          Entry.Name("entities/corrections.ndjson") -> CatalogueAuxiliary.Import(corrections = corrected),
          Entry.Name("entities/event-candidates.ndjson") -> CatalogueAuxiliary.Import(candidates = proposed),
          Entry.Name("entities/event-checks.ndjson") -> CatalogueAuxiliary.Import(checks =
            checks.map(value => CatalogueAuxiliary.Check(value.eventUid, value.checkedAt))
          ),
          CatalogueLine.Override.entry -> CatalogueAuxiliary.Import(overrides = overridden),
          Entry.Name("entities/place-removals.ndjson") -> CatalogueAuxiliary.Import(removals =
            removals.map(value =>
              CatalogueAuxiliary.Removal(
                placeRenames.getOrElse(value.placeId, value.placeId),
                value.label,
                value.reason,
                value.removedAt
              )
            )
          ),
          Entry.Name("entities/gazetteer-aliases.ndjson") -> CatalogueAuxiliary.Import(gazetteerAliases =
            gazetteered.map(value =>
              CatalogueAuxiliary.GazetteerAlias(
                Place.Alias(value.alias, placeRenames.getOrElse(value.placeId, value.placeId)),
                value.createdAt
              )
            )
          )
        ),
        plan.merge.omittedAliases.map(value =>
          value.entry -> Alias.Removed(
            Alias.Name.lift.carried(value.name),
            value.record,
            site.origin,
            Record.Time.lift
              .carried(Bundle.Time.advanced(now = Bundle.Time.now(site.clock), previous = Some(value.created)))
          )
        ),
        Bundle.Time.now(site.clock)
      )

    private def held(referenced: Set[Place.Id]): Either[Problems, Unit] =
      if referenced.isEmpty then Right(())
      else
        reader.snapshot(places.named(referenced, Set.empty)).flatMap { found =>
          val missing = referenced -- found.map(_.id)
          Either.cond(
            missing.isEmpty,
            (),
            NonEmptyVector.one(Bundle.Refused.MissingReference(Kind.Event.entry, Number.count(missing.size)))
          )
        }

  final class Writer(
      places: PlaceExchange,
      periods: PeriodExchange,
      events: EventExchange,
      attestations: AttestationExchange,
      auxiliary: CatalogueAuxiliary,
      identity: IdentityExchange
  ) extends ImportBindings.Writer:
    def owner: Contribution.Owner = CatalogueProtocol.contribution.owner
    def write(
        batch: ImportBindings.Batch,
        dispatch: ImportBindings.Dispatch,
        creator: Creator,
        blobs: ImportBindings.Blobs^
    )(using
        WriteTx,
        Granted.SettingsWrite
    ): Either[Problems, Unit] =
      val _ = blobs
      given Creator = creator
      batch match
        case value: Batch =>
          val written =
            if dispatch.entry == Kind.Event.entry && dispatch.step.rank == Entry.Rank(41) then
              value.removedEvents.foldLeft[Either[Problems, Unit]](Right(())) { (done, tombstone) =>
                for
                  _ <- done
                  _ <- events.removed(tombstone.record)
                  _ <- identity.bury(tombstone)
                yield ()
              }
            else if dispatch.entry == Kind.Place.entry && dispatch.step.rank == Entry.Rank(31) then
              value.removedPlaces
                .foldLeft[Either[Problems, Unit]](Right(())) { (done, tombstone) =>
                  for
                    _ <- done
                    _ <- places.removed(tombstone.record)
                    _ <- identity.bury(tombstone)
                  yield ()
                }
                .flatMap(_ => places.imported(value.places, value.at))
            else if dispatch.entry == Kind.Period.entry then periods.imported(value.periods, value.at)
            else if dispatch.entry == Kind.Event.entry && dispatch.step.rank == Entry.Rank(46) then
              events.imported(value.events, value.at)
            else if dispatch.entry == Kind.Attestation.entry && dispatch.step.rank == Entry.Rank(103) then
              for
                _ <- attestations.imported(value.attestations)
                _ <- value.anchored.foldLeft[Either[Problems, Unit]](Right(())) { (done, fix) =>
                  done.flatMap(_ => attestations.anchored(fix._1, fix._2, value.at))
                }
                _ <- value.unanchored.foldLeft[Either[Problems, Unit]](Right(())) { (done, uid) =>
                  for
                    _ <- done
                    origin <- attestations.removed(uid)
                    _ <- origin.fold[Either[Problems, Unit]](Right(()))(found =>
                      identity.bury(
                        Tombstone(uid, Kind.Attestation.record, found, Record.Time.lift.carried(value.at))
                      )
                    )
                  yield ()
                }
              yield ()
            else value.auxiliary.get(dispatch.entry).fold[Either[Problems, Unit]](Right(()))(auxiliary.imported)
          val omitted = value.omitted.filter(_._1 == dispatch.entry)
          val aliased = value.auxiliary
            .get(dispatch.entry)
            .toVector
            .flatMap(imported =>
              imported.placeAliases.map(value => Alias.Name.lift.carried(value.value.alias)) ++
                imported.gazetteerAliases.map(value => Alias.Name.lift.carried(value.value.alias)) ++
                imported.eventAliases.map(value => Alias.Name.lift.carried(value.alias))
            )
            .distinct
          written.flatMap { _ =>
            val revived =
              if dispatch.entry == Kind.Place.entry then value.places.map(_.mark.uid)
              else if dispatch.entry == Kind.Period.entry then value.periods.flatMap(_.mark.map(_.uid))
              else if dispatch.entry == Kind.Event.entry then value.events.map(_.mark.uid)
              else if dispatch.entry == Kind.Attestation.entry then value.attestations.map(_.mark.uid)
              else Vector.empty
            revived
              .foldLeft[Either[Problems, Unit]](Right(()))((done, uid) => done.flatMap(_ => identity.revive(uid)))
              .flatMap(_ =>
                aliased.foldLeft[Either[Problems, Unit]](Right(()))((done, name) =>
                  done.flatMap(_ => identity.reviveAlias(name))
                )
              )
              .flatMap(_ =>
                omitted.foldLeft[Either[Problems, Unit]](Right(()))((done, row) =>
                  done.flatMap(_ => identity.removeAlias(row._2))
                )
              )
          }
        case _ => Left(invalid(dispatch.entry))

  private def read[A: JsonValueCodec](entries: Vector[PlanMerge.Entry], name: Entry.Name): Either[Problems, Vector[A]] =
    try Right(entries.filter(_.name == name).map(entry => readFromString[A](Text.raw(entry.payload))))
    catch case _: JsonReaderException => Left(invalid(name))

  private def traverse[A, B](values: Vector[A])(read: A => Either[Problems, B]): Either[Problems, Vector[B]] =
    values.foldLeft[Either[Problems, Vector[B]]](Right(Vector.empty))((done, value) =>
      for previous <- done; next <- read(value) yield previous :+ next
    )

  private def invalid(name: Entry.Name): Problems =
    NonEmptyVector.one(Bundle.Refused.InvalidRecord(name, Bundle.File.Lines(1)))

  private object Text extends Newtype[String, Pure]:
    def raw(value: Bundle.Payload): String = unwrap(lift.carried(value))
    def embedded(value: Json): String = value match
      case Json.Str(text) => text
      case other          => writeToString(other)
    def created(value: Event.CreatedAt): String = unwrap(lift.carried(value))

  private object Number extends Newtype[Int, Pure]:
    def count(value: Int): Bundle.Reference.Count = Bundle.Reference.Count.lift.carried(carry(value))

  private object Moment extends Newtype[Instant, Pure]:
    def parse(value: Event.CreatedAt): Either[Problems, Bundle.Time] =
      try Right(Bundle.Time.lift.carried(carry(Instant.parse(Text.created(value)))))
      catch case _: DateTimeParseException => Left(invalid(Kind.Attestation.entry))
