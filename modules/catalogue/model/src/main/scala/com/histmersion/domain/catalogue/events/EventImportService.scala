package com.histmersion
package domain.catalogue.events

import domain.catalogue.evidence.EventLinkService
import domain.catalogue.places.{CatalogueState, Place}
import domain.kernel.creator.Creator
import domain.kernel.database.{ReadTx, Transactor, WriteTx}
import domain.kernel.grant.Granted
import domain.kernel.problem.Problems
import domain.kernel.time.Year
import kernel.{Newtype, Refusal}
import util.nonempty.NonEmptyVector

import com.github.plokhotnyuk.jsoniter_scala.core.readFromString
import hearth.kindlings.jsoniterjson.Json
import hearth.kindlings.jsoniterjson.codec.JsonCodec.jsonValueCodec
import io.github.iltotore.iron.constraint.any.Pure

import java.util.concurrent.atomic.AtomicReference
import scala.util.Try

trait EventImportService:
  def importCatalogue(
      request: EventImportService.Request,
      progress: EventImportService.Progress -> Unit
  )(using Creator)(using Granted.CatalogueWrite): Either[Problems, EventImportService.Report]
  def rederive(
      request: EventImportService.RederiveRequest,
      progress: EventImportService.Progress -> Unit
  )(using Creator)(using Granted.CatalogueWrite): Either[Problems, EventImportService.RederiveReport]
  def candidates(
      request: EventImportService.CandidatesRequest,
      progress: EventImportService.Progress -> Unit
  )(using
      Creator
  )(using Granted.CatalogueRead, Granted.CatalogueWrite): Either[Problems, EventImportService.CandidatesReport]

object EventImportService:
  type Progress = Progress.T
  object Progress extends Newtype[String, Pure]:
    private[catalogue] def lifted(raw: String): Progress = carry(raw)
    private[catalogue] def rawOf(value: Progress): String = unwrap(value)

  type DryRun = DryRun.T
  object DryRun extends Newtype[Boolean, Pure]:
    private[catalogue] def lifted(raw: Boolean): DryRun = carry(raw)
    private[catalogue] def rawOf(value: DryRun): Boolean = unwrap(value)

  type Count = Count.T
  object Count extends Newtype[Int, Pure]:
    private[catalogue] def counted(raw: Int): Count = carry(raw)
    private[catalogue] def rawOf(value: Count): Int = unwrap(value)

  type All = All.T
  object All extends Newtype[Boolean, Pure]:
    private[catalogue] def lifted(raw: Boolean): All = carry(raw)
    private[catalogue] def rawOf(value: All): Boolean = unwrap(value)

  final case class Request(
      provider: Event.CatalogueInfo.Id,
      dryRun: DryRun,
      from: Option[Year],
      to: Option[Year],
      limit: Option[Request.Limit],
      bbox: Option[Request.Bbox],
      minVei: Option[Request.MinVei],
      minMagnitude: Option[Request.MinMagnitude],
      refresh: DryRun
  )

  object Request:
    type Limit = Limit.T
    object Limit extends Newtype[Int, Pure]:
      private[catalogue] def lifted(raw: Int): Limit = carry(raw)
      private[catalogue] def rawOf(value: Limit): Int = unwrap(value)

    type Bbox = Bbox.T
    object Bbox extends Newtype[String, Pure]:
      private[catalogue] def lifted(raw: String): Bbox = carry(raw)
      private[catalogue] def rawOf(value: Bbox): String = unwrap(value)

    type MinVei = MinVei.T
    object MinVei extends Newtype[Int, Pure]:
      private[catalogue] def lifted(raw: Int): MinVei = carry(raw)
      private[catalogue] def rawOf(value: MinVei): Int = unwrap(value)

    type MinMagnitude = MinMagnitude.T
    object MinMagnitude extends Newtype[Double, Pure]:
      private[catalogue] def lifted(raw: Double): MinMagnitude = carry(raw)
      private[catalogue] def rawOf(value: MinMagnitude): Double = unwrap(value)

  final case class CatalogueQuery(
      provider: Event.CatalogueInfo.Id,
      from: Option[Year],
      to: Option[Year],
      limit: Option[Request.Limit],
      bbox: Option[Request.Bbox],
      minVei: Option[Request.MinVei],
      minMagnitude: Option[Request.MinMagnitude]
  )

  final case class CataloguePart(
      name: CataloguePart.Name,
      records: Vector[Event.CatalogueRecord]
  )

  object CataloguePart:
    type Name = Name.T
    object Name extends Newtype[String, Pure]:
      private[catalogue] def lifted(raw: String): Name = carry(raw)
      private[catalogue] def rawOf(value: Name): String = unwrap(value)

  trait CatalogueReader:
    def read(query: CatalogueQuery): Either[Problems, Vector[CataloguePart]]

  object CatalogueReader:
    def none: CatalogueReader = _ => Right(Vector.empty)

  final case class Report(
      provider: Event.CatalogueInfo.Id,
      licence: Event.CatalogueInfo.Licence,
      citation: Event.CatalogueInfo.Citation,
      dryRun: DryRun,
      records: Count,
      kept: Count,
      created: Count,
      merged: Count,
      matched: Count,
      updated: Count,
      pending: Count,
      failed: Vector[Report.Failed],
      skipped: Vector[Report.Skipped],
      byKind: Vector[Report.ByKind],
      parts: Count,
      requests: Count,
      corrections: Report.Corrections,
      matchedEvents: Vector[Event.Id]
  )

  object Report:
    type Failed = Failed.T
    object Failed extends Newtype[String, Pure]:
      private[catalogue] def lifted(raw: String): Failed = carry(raw)
      private[catalogue] def rawOf(value: Failed): String = unwrap(value)

    final case class Skipped(key: Skipped.Key, n: Skipped.N)

    object Skipped:
      type Key = Key.T
      object Key extends Newtype[String, Pure]:
        private[catalogue] def lifted(raw: String): Key = carry(raw)
        private[catalogue] def rawOf(value: Key): String = unwrap(value)

      type N = N.T
      object N extends Newtype[Int, Pure]:
        private[catalogue] def counted(raw: Int): N = carry(raw)
        private[catalogue] def rawOf(value: N): Int = unwrap(value)

    final case class ByKind(key: ByKind.Key, n: ByKind.N)

    object ByKind:
      type Key = Key.T
      object Key extends Newtype[String, Pure]:
        private[catalogue] def lifted(raw: String): Key = carry(raw)
        private[catalogue] def rawOf(value: Key): String = unwrap(value)

      type N = N.T
      object N extends Newtype[Int, Pure]:
        private[catalogue] def counted(raw: Int): N = carry(raw)
        private[catalogue] def rawOf(value: N): Int = unwrap(value)

    final case class Corrections(kept: Count, retired: Count, conflicts: Count)

  final case class RederiveRequest(
      provider: Option[Event.CatalogueInfo.Id],
      dryRun: DryRun
  )

  final case class RederiveReport(
      providers: Vector[Event.CatalogueInfo.Id],
      records: Count,
      changed: Count,
      updated: Count,
      corrections: Report.Corrections,
      examples: Vector[RederiveReport.Example]
  )

  object RederiveReport:
    type Example = Example.T
    object Example extends Newtype[String, Pure]:
      private[catalogue] def lifted(raw: String): Example = carry(raw)
      private[catalogue] def rawOf(value: Example): String = unwrap(value)

  final case class CandidatesRequest(
      all: All,
      event: Option[Event.Id],
      limit: Option[Request.Limit]
  )

  final case class CandidatesReport(
      events: Count,
      computed: Count,
      candidates: Count
  )

  final case class Planned(
      parts: Vector[CataloguePart],
      records: Vector[Event.CatalogueRecord],
      kept: Vector[Event.CatalogueRecord],
      skipped: Vector[Report.Skipped],
      byKind: Vector[Report.ByKind],
      created: Vector[(Event.Id, Event.CatalogueRecord)],
      matched: Vector[(Event.Id, Event.CatalogueRecord)],
      merged: Count,
      requests: Count
  )

  def plan(
      request: Request,
      parts: Vector[CataloguePart],
      stored: Vector[(Event.Id, Event.CatalogueRecord)]
  ): Either[Problems, Planned] =
    val records = parts.flatMap(_.records)
    val storedByKey: Map[(String, String), Event.Id] = stored
      .map((id, record) =>
        (
          (
            Event.CatalogueRecord.Provider.rawOf(record.provider),
            Event.CatalogueRecord.ProviderId.rawOf(record.providerId)
          ),
          id
        )
      )
      .toMap
    val skipped = Vector.newBuilder[Report.Skipped]
    val kept = Vector.newBuilder[Event.CatalogueRecord]
    records.foreach { record =>
      val outer = record.timeSpan.outer
      val afterTo = request.to.exists(t => outer.exists(_._1.rawValue > t.rawValue))
      val beforeFrom = request.from.exists(f => outer.exists(_._2.rawValue < f.rawValue))
      val lowVei = request.minVei.exists(v =>
        Event.CatalogueRecord.Vei.rawOf(record.vei.getOrElse(Event.CatalogueRecord.Vei.lifted(0))) < Request.MinVei
          .rawOf(v)
      )
      val lowMagnitude = request.minMagnitude.exists(m =>
        Event.CatalogueRecord.Magnitude
          .rawOf(record.magnitude.getOrElse(Event.CatalogueRecord.Magnitude.lifted(0.0))) < Request.MinMagnitude
          .rawOf(m)
      )
      if afterTo then
        skipped += Report.Skipped(
          Report.Skipped.Key.lifted(s"after ${request.to.fold("")(_.rawValue.toString)}"),
          Report.Skipped.N.counted(1)
        )
      else if beforeFrom then
        skipped += Report.Skipped(
          Report.Skipped.Key.lifted(s"before ${request.from.fold("")(_.rawValue.toString)}"),
          Report.Skipped.N.counted(1)
        )
      else if lowVei then
        skipped += Report.Skipped(
          Report.Skipped.Key.lifted(s"vei < ${request.minVei.fold("")(v => Request.MinVei.rawOf(v).toString)}"),
          Report.Skipped.N.counted(1)
        )
      else if lowMagnitude then
        skipped += Report.Skipped(
          Report.Skipped.Key
            .lifted(s"magnitude < ${request.minMagnitude.fold("")(m => Request.MinMagnitude.rawOf(m).toString)}"),
          Report.Skipped.N.counted(1)
        )
      else kept += record
    }
    val skippedMerged: Vector[Report.Skipped] = skipped
      .result()
      .groupBy(_.key)
      .toVector
      .map { (key: Report.Skipped.Key, rows: Vector[Report.Skipped]) =>
        Report.Skipped(key, Report.Skipped.N.counted(rows.map(r => Report.Skipped.N.rawOf(r.n)).sum))
      }
      .sortBy(r => Report.Skipped.Key.rawOf(r.key))
    val keptRecords = kept.result()
    val byKind: Vector[Report.ByKind] = keptRecords
      .groupBy(r => Event.Kind.rawOf(EventTaxonomy.canonical(r.kind)))
      .toVector
      .map { (k: String, rs: Vector[Event.CatalogueRecord]) =>
        Report.ByKind(Report.ByKind.Key.lifted(k), Report.ByKind.N.counted(rs.size))
      }
      .sortBy(b => Report.ByKind.Key.rawOf(b.key))
    val created = Vector.newBuilder[(Event.Id, Event.CatalogueRecord)]
    val matched = Vector.newBuilder[(Event.Id, Event.CatalogueRecord)]
    val groups: Vector[Vector[Event.CatalogueRecord]] =
      keptRecords
        .groupBy(r =>
          r.group.map(Event.CatalogueRecord.Group.rawOf).getOrElse(Event.CatalogueRecord.ProviderId.rawOf(r.providerId))
        )
        .toVector
        .map(_._2)
    var merged = 0
    groups.foreach { group =>
      val representative = group.head
      val key = (
        Event.CatalogueRecord.Provider.rawOf(representative.provider),
        Event.CatalogueRecord.ProviderId.rawOf(representative.providerId)
      )
      val eventId = storedByKey.get(key).getOrElse(Event.Id.lifted(s"${key._1}_${key._2}"))
      if storedByKey.contains(key) then matched += ((eventId, representative))
      else created += ((eventId, representative))
      merged += group.size - 1
    }
    Right(
      Planned(
        parts = parts,
        records = records,
        kept = keptRecords,
        skipped = skippedMerged,
        byKind = byKind,
        created = created.result(),
        matched = matched.result(),
        merged = Count.counted(merged),
        requests = Count.counted(parts.size)
      )
    )

  def progressOf(provider: Event.CatalogueInfo.Id, planned: Planned, report: Report): Progress =
    Progress.lifted(
      s"${Event.CatalogueInfo.Id.rawOf(provider)}: ${planned.records.size} record(s) read, ${planned.kept.size} kept · " +
        s"created ${Count.rawOf(report.created)} event(s), ${Count.rawOf(report.merged)} merged with another record of the same thing, " +
        s"${Count.rawOf(report.matched)} matched to stored events · kinds: ${report.byKind.map(b => s"${Report.ByKind.Key.rawOf(b.key)} ${Report.ByKind.N.rawOf(b.n)}").mkString(", ")} · " +
        s"skipped: ${report.skipped.map(s => s"${Report.Skipped.Key.rawOf(s.key)} ${Report.Skipped.N.rawOf(s.n)}").mkString(", ")}"
    )

  def importerCreator(provider: Event.CatalogueInfo.Id): Creator =
    def known[A](parsed: Either[Refusal[A], A]): Creator.Part[A] =
      parsed.fold(_ => Creator.Part.Unrecorded, Creator.Part.Known(_))
    Creator.Automated(
      plugin = known(
        Creator.Plugin.lift.parsed(Event.CatalogueInfo.Id.lifted(s"events-${Event.CatalogueInfo.Id.rawOf(provider)}"))
      ),
      workflow = known(Creator.Workflow.lift.parsed(Event.CatalogueInfo.Id.lifted("event-import"))),
      agent = Creator.Part.Known(Creator.Agent.Code),
      surface = Creator.Part.Known(Creator.Surface.Internal)
    )

  def spanOf(record: Event.CatalogueRecord): Event.TimeSpan =
    (record.central, record.plusMinus) match
      case (Some(central), Some(plusMinus)) =>
        val c = Event.Central.rawOf(central)
        val p = Event.PlusMinus.rawOf(plusMinus)
        Event.TimeSpan(
          notBefore = Year.lift.parsed(Event.RawYear.lifted(c - p)).toOption,
          beginBy = None,
          endFrom = None,
          notAfter = Year.lift.parsed(Event.RawYear.lifted(c + p)).toOption
        )
      case _ => record.timeSpan

  private def recordGeometry(record: Event.CatalogueRecord): Option[Event.Geometry] =
    record.lat.zip(record.lon).map { (lat, lon) =>
      Event.Geometry.lifted(s"""{"type":"Point","coordinates":[${Place.Lon.rawOf(lon)},${Place.Lat.rawOf(lat)}]}""")
    }

  final case class Refreshed(
      label: Event.Label,
      kind: Event.Kind,
      timeSpan: Event.TimeSpan,
      central: Option[Event.Central],
      plusMinus: Option[Event.PlusMinus],
      datingMethod: Option[Event.DatingMethod],
      historicity: Event.Historicity,
      description: Option[Event.Description],
      geometry: Option[Event.Geometry],
      names: Vector[Event.Names],
      wikidata: Option[Event.Wikidata]
  )

  def refreshOf(
      record: Event.CatalogueRecord,
      kept: Map[String, String],
      mergeNames: Vector[Event.Names],
      keepWikidata: Option[Event.Wikidata]
  ): Refreshed =
    def keptJson(field: String): Option[Json] =
      kept.get(field).flatMap(raw => Try(readFromString[Json](raw)(using jsonValueCodec)).toOption)
    def keptText(field: String): Option[Option[String]] =
      keptJson(field).map(_.asString)
    def keptSpan: Option[Event.TimeSpan] =
      keptJson("timeSpan").flatMap(_.asObject).map { ts =>
        def year(field: String): Option[Year] =
          ts(field)
            .flatMap(_.asNumber)
            .map(_.toString.toLongOption)
            .flatten
            .flatMap(raw => Year.lift.parsed(Event.RawYear.lifted(raw)).toOption)
        Event.TimeSpan(
          notBefore = year("notBefore"),
          beginBy = year("beginBy"),
          endFrom = year("endFrom"),
          notAfter = year("notAfter")
        )
      }
    val spanKept = kept.contains("timeSpan")
    Refreshed(
      label = keptText("label").flatten.map(Event.Label.lifted(_)).getOrElse(record.label),
      kind = keptText("kind").flatten.map(Event.Kind.lifted(_)).getOrElse(record.kind),
      timeSpan = keptSpan.getOrElse(spanOf(record)),
      central = if spanKept then None else record.central,
      plusMinus = if spanKept then None else record.plusMinus,
      datingMethod = if spanKept then None else record.datingMethod,
      historicity = keptText("historicity").flatten.map(Event.Historicity.lifted(_)).getOrElse(record.historicity),
      description = keptText("description").map(_.map(Event.Description.lifted(_))).getOrElse(record.description),
      geometry = keptText("geometry") match
        case Some(value) => value.map(Event.Geometry.lifted(_))
        case None        => recordGeometry(record),
      names = ((Event.Names.lifted(Event.Label.rawOf(record.label)) +: record.names) ++ mergeNames).distinct,
      wikidata = keepWikidata.orElse(record.wikidata)
    )

  def keptOf(
      reconciled: Vector[(Event.Correction.Field, Event.Correction.Outcome, Event.Correction.Value)]
  ): Map[String, String] =
    reconciled.flatMap { (field, outcome, value) =>
      if outcome != Event.Correction.Outcome.Retire then
        Vector((Event.Correction.Field.rawOf(field), Event.Correction.Value.rawOf(value)))
      else Vector.empty
    }.toMap

  private[catalogue] def refreshChanged(before: Event, after: Event): Boolean =
    before.label != after.label || before.kind != after.kind || before.timeSpan != after.timeSpan ||
      before.central != after.central || before.plusMinus != after.plusMinus ||
      before.datingMethod != after.datingMethod || before.historicity != after.historicity ||
      before.description != after.description

  trait Repository:
    def storedRecords(provider: Option[Event.CatalogueInfo.Id])(using
        ReadTx
    ): Either[Problems, Vector[(Event.Id, Event.CatalogueRecord)]]
    def partsDone(provider: Event.CatalogueInfo.Id)(using ReadTx): Either[Problems, Set[CataloguePart.Name]]
    def correctionsOf(id: Event.Id)(using ReadTx): Either[Problems, Vector[Event.Correction]]
    def upstreamOf(id: Event.Id)(using ReadTx): Either[Problems, Option[(Event.Correction.Upstream, String)]]
    def upsertImported(
        eventId: Event.Id,
        record: Event.CatalogueRecord,
        creator: Creator
    )(using WriteTx): Either[Problems, Unit]
    def reconcileCorrections(
        eventId: Event.Id,
        upstreamNow: Map[String, String]
    )(using
        WriteTx
    ): Either[Problems, Vector[(Event.Correction.Field, Event.Correction.Outcome, Event.Correction.Value)]]
    def refreshDiff(
        eventId: Event.Id,
        record: Event.CatalogueRecord,
        kept: Map[String, String]
    )(using ReadTx): Either[Problems, Boolean]
    def refreshEvent(
        eventId: Event.Id,
        record: Event.CatalogueRecord,
        kept: Map[String, String]
    )(using WriteTx): Either[Problems, Boolean]
    def markPart(provider: Event.CatalogueInfo.Id, part: CataloguePart.Name, records: Count)(using
        WriteTx
    ): Either[Problems, Unit]
    def clearParts(provider: Event.CatalogueInfo.Id)(using WriteTx): Either[Problems, Unit]

  def apply(
      transactor: Transactor,
      repository: Repository,
      reader: CatalogueReader,
      catalogues: Vector[Event.CatalogueInfo],
      links: EventLinkService,
      sources: Event.Query.SourceFilter
  ): EventImportService =
    Implementation(transactor, repository, reader, catalogues, links, sources)

  final private class Implementation(
      transactor: Transactor,
      repository: Repository,
      reader: CatalogueReader,
      catalogues: Vector[Event.CatalogueInfo],
      links: EventLinkService,
      sources: Event.Query.SourceFilter
  ) extends EventImportService:
    private def infoOf(provider: Event.CatalogueInfo.Id): Either[Problems, Event.CatalogueInfo] =
      catalogues
        .find(c => Event.CatalogueInfo.Id.rawOf(c.id) == Event.CatalogueInfo.Id.rawOf(provider))
        .toRight(NonEmptyVector.one(Event.Problem.Missing(providerAsEventId(provider))))

    private def providerAsEventId(provider: Event.CatalogueInfo.Id): Event.Id =
      Event.Id.lifted(Event.CatalogueInfo.Id.rawOf(provider))

    private def applyImport(
        request: EventImportService.Request,
        planned: EventImportService.Planned
    )(using WriteTx, Creator): Either[Problems, (Vector[(Event.Correction.Field, Event.Correction.Outcome)], Int)] =
      for
        _ <-
          if DryRun.rawOf(request.refresh) && !DryRun.rawOf(request.dryRun) then repository.clearParts(request.provider)
          else Right(())
        _ <- planned.parts.foldLeft[Either[Problems, Unit]](Right(())) { (acc: Either[Problems, Unit], part) =>
          acc.flatMap(_ =>
            if DryRun.rawOf(request.dryRun) then Right(())
            else repository.markPart(request.provider, part.name, Count.counted(part.records.size))
          )
        }
        _ <- planned.created.foldLeft[Either[Problems, Unit]](Right(())) { (acc: Either[Problems, Unit], pair) =>
          acc.flatMap(_ =>
            if DryRun.rawOf(request.dryRun) then Right(())
            else repository.upsertImported(pair._1, pair._2, summon[Creator])
          )
        }
        matchedWork <- planned.matched.foldLeft[
          Either[Problems, (Vector[(Event.Correction.Field, Event.Correction.Outcome)], Int)]
        ](Right((Vector.empty[(Event.Correction.Field, Event.Correction.Outcome)], 0))) {
          (acc: Either[Problems, (Vector[(Event.Correction.Field, Event.Correction.Outcome)], Int)], pair) =>
            acc.flatMap { (found: Vector[(Event.Correction.Field, Event.Correction.Outcome)], updated: Int) =>
              if DryRun.rawOf(request.dryRun) then Right((found, updated))
              else
                for
                  reconciled <- repository.reconcileCorrections(
                    pair._1,
                    EventService.upstreamFields(Event.CatalogueRecord.Raw.rawOf(pair._2.raw))
                  )
                  changed <- repository.refreshEvent(pair._1, pair._2, EventImportService.keptOf(reconciled))
                yield (
                  found ++ reconciled.map((field, outcome, _) => (field, outcome)),
                  updated + (if changed then 1 else 0)
                )
            }
        }
      yield matchedWork

    def importCatalogue(
        request: EventImportService.Request,
        progress: EventImportService.Progress -> Unit
    )(using creator: Creator)(using grant: Granted.CatalogueWrite): Either[Problems, EventImportService.Report] =
      val importer = EventImportService.importerCreator(request.provider)
      infoOf(request.provider).flatMap { info =>
        reader
          .read(
            CatalogueQuery(
              provider = request.provider,
              from = request.from,
              to = request.to,
              limit = request.limit,
              bbox = request.bbox,
              minVei = request.minVei,
              minMagnitude = request.minMagnitude
            )
          )
          .flatMap { parts =>
            transactor.read(repository.storedRecords(Some(request.provider))).flatMap { stored =>
              EventImportService.plan(request, parts, stored).flatMap { planned =>
                planned.parts.foreach { part =>
                  progress(
                    EventImportService.Progress.lifted(
                      s"${Event.CatalogueInfo.Id.rawOf(request.provider)}: part " +
                        s"${EventImportService.CataloguePart.Name.rawOf(part.name)} · ${part.records.size} record(s)"
                    )
                  )
                }
                transactor
                  .write[(Vector[(Event.Correction.Field, Event.Correction.Outcome)], Int)] {
                    given Creator = importer
                    applyImport(request, planned)
                  }
                  .map { (written: (Vector[(Event.Correction.Field, Event.Correction.Outcome)], Int)) =>
                    val (outcomes, updated) = written
                    val report = EventImportService.Report(
                      provider = request.provider,
                      licence = info.licence,
                      citation = info.citation,
                      dryRun = request.dryRun,
                      records = Count.counted(planned.records.size),
                      kept = Count.counted(planned.kept.size),
                      created = Count.counted(planned.created.size),
                      merged = planned.merged,
                      matched = Count.counted(planned.matched.size),
                      updated = Count.counted(updated),
                      pending = Count.counted(0),
                      failed = Vector.empty,
                      skipped = planned.skipped,
                      byKind = planned.byKind,
                      parts = Count.counted(planned.parts.size),
                      requests = planned.requests,
                      corrections = EventImportService.Report.Corrections(
                        kept = Count.counted(outcomes.count(_._2 == Event.Correction.Outcome.Keep)),
                        retired = Count.counted(outcomes.count(_._2 == Event.Correction.Outcome.Retire)),
                        conflicts = Count.counted(outcomes.count(_._2 == Event.Correction.Outcome.Conflict))
                      ),
                      matchedEvents = planned.matched.map(_._1)
                    )
                    progress(EventImportService.progressOf(request.provider, planned, report))
                    report
                  }
              }
            }
          }
      }

    private def applyRederive(
        request: EventImportService.RederiveRequest,
        stored: Vector[(Event.Id, Event.CatalogueRecord)]
    )(using WriteTx): Either[Problems, (Int, Vector[EventImportService.RederiveReport.Example])] =
      def loop(
          remaining: Vector[(Event.Id, Event.CatalogueRecord)],
          updated: Int,
          examples: Vector[EventImportService.RederiveReport.Example]
      ): Either[Problems, (Int, Vector[EventImportService.RederiveReport.Example])] =
        remaining.headOption match
          case None                    => Right((updated, examples))
          case Some((eventId, record)) =>
            repository.refreshDiff(eventId, record, Map.empty).flatMap { changed =>
              val nextExamples =
                if changed then examples :+ EventImportService.RederiveReport.Example.lifted(s"$eventId re-derived")
                else examples
              val write =
                if DryRun.rawOf(request.dryRun) then Right(())
                else
                  repository
                    .reconcileCorrections(
                      eventId,
                      EventService.upstreamFields(Event.CatalogueRecord.Raw.rawOf(record.raw))
                    )
                    .flatMap { reconciled =>
                      repository.refreshEvent(eventId, record, EventImportService.keptOf(reconciled)).map(_ => ())
                    }
              write.flatMap(_ =>
                loop(
                  remaining.tail,
                  updated + (if changed && !DryRun.rawOf(request.dryRun) then 1 else 0),
                  nextExamples
                )
              )
            }
      loop(stored, 0, Vector.empty)

    def rederive(
        request: EventImportService.RederiveRequest,
        progress: EventImportService.Progress -> Unit
    )(using
        creator: Creator
    )(using grant: Granted.CatalogueWrite): Either[Problems, EventImportService.RederiveReport] =
      transactor.read(repository.storedRecords(request.provider)).flatMap { stored =>
        transactor
          .write[(Int, Vector[EventImportService.RederiveReport.Example])] {
            applyRederive(request, stored)
          }
          .map { (outcomes: (Int, Vector[EventImportService.RederiveReport.Example])) =>
            val (updated, examples) = outcomes
            val report = EventImportService.RederiveReport(
              providers = request.provider.toVector,
              records = Count.counted(stored.size),
              changed = Count.counted(examples.size),
              updated = Count.counted(updated),
              corrections = EventImportService.Report.Corrections(
                kept = Count.counted(0),
                retired = Count.counted(0),
                conflicts = Count.counted(0)
              ),
              examples = examples
            )
            progress(
              EventImportService.Progress.lifted(s"re-derived ${stored.size} record(s), $updated updated")
            )
            report
          }
      }

    def candidates(
        request: EventImportService.CandidatesRequest,
        progress: EventImportService.Progress -> Unit
    )(using
        creator: Creator
    )(using
        read: Granted.CatalogueRead,
        write: Granted.CatalogueWrite
    ): Either[Problems, EventImportService.CandidatesReport] =
      for
        ids <- links.eventsToCheck(request.all, request.event, request.limit.map(Request.Limit.rawOf), sources)
        worked <- ids.foldLeft(Right((0, 0)): Either[Problems, (Int, Int)]) { (acc, id) =>
          acc.flatMap { (events, cands) =>
            links.recompute(id).map(found => (events + 1, cands + found.candidates.size))
          }
        }
      yield
        val (computed, listed) = worked
        val report = EventImportService.CandidatesReport(
          events = Count.counted(ids.size),
          computed = Count.counted(computed),
          candidates = Count.counted(listed)
        )
        progress(
          EventImportService.Progress.lifted(s"computed candidates for ${ids.size} event(s), $listed candidate(s)")
        )
        report

  final class InMemory(
      state: AtomicReference[CatalogueState],
      reader: CatalogueReader,
      catalogues: Vector[Event.CatalogueInfo],
      links: EventLinkService,
      sources: Event.Query.SourceFilter = Event.Query.SourceFilter.none
  ) extends EventImportService:
    private def catalogue: CatalogueState = state.get()

    private def storedRecords(provider: Option[Event.CatalogueInfo.Id]): Vector[(Event.Id, Event.CatalogueRecord)] =
      val out = Vector.newBuilder[(Event.Id, Event.CatalogueRecord)]
      catalogue.catalogueRecords.foreach { (id: Event.Id, records: Vector[Event.CatalogueRecord]) =>
        records.foreach { record =>
          if provider.forall(p =>
              Event.CatalogueRecord.Provider.rawOf(record.provider) == Event.CatalogueInfo.Id.rawOf(p)
            )
          then out += (id -> record)
        }
      }
      out.result()

    def importCatalogue(
        request: EventImportService.Request,
        progress: EventImportService.Progress -> Unit
    )(using creator: Creator)(using grant: Granted.CatalogueWrite): Either[Problems, EventImportService.Report] =
      val provider = request.provider
      catalogues
        .find(c => c.id == provider)
        .toRight(NonEmptyVector.one(Event.Problem.Missing(Event.Id.lifted(Event.CatalogueInfo.Id.rawOf(provider)))))
        .flatMap { info =>
          reader
            .read(
              CatalogueQuery(
                provider = request.provider,
                from = request.from,
                to = request.to,
                limit = request.limit,
                bbox = request.bbox,
                minVei = request.minVei,
                minMagnitude = request.minMagnitude
              )
            )
            .flatMap { parts =>
              EventImportService.plan(request, parts, storedRecords(Some(provider))).map { planned =>
                planned.parts.foreach { part =>
                  progress(
                    EventImportService.Progress.lifted(
                      s"${Event.CatalogueInfo.Id.rawOf(provider)}: part " +
                        s"${EventImportService.CataloguePart.Name.rawOf(part.name)} · ${part.records.size} record(s)"
                    )
                  )
                }
                var correctionsKept = 0
                var correctionsRetired = 0
                var correctionsConflicts = 0
                var updatedCount = 0
                if !DryRun.rawOf(request.dryRun) then
                  val _ = state.updateAndGet { s =>
                    var next = s
                    if DryRun.rawOf(request.refresh) then
                      next = next.copy(importParts = next.importParts - Event.CatalogueInfo.Id.rawOf(provider))
                    planned.parts.foreach { part =>
                      val partsOfProvider =
                        next.importParts.getOrElse(Event.CatalogueInfo.Id.rawOf(provider), Map.empty)
                      next = next.copy(importParts =
                        next.importParts.updated(
                          Event.CatalogueInfo.Id.rawOf(provider),
                          partsOfProvider + (CataloguePart.Name.rawOf(part.name) -> part.records.size)
                        )
                      )
                    }
                    planned.created.foreach { (eventId, record) =>
                      val span = EventImportService.spanOf(record)
                      val event = Event(
                        id = eventId,
                        label = record.label,
                        kind = record.kind,
                        timeSpan = span,
                        historicity = record.historicity,
                        placeId = None,
                        parentId = None,
                        description = record.description,
                        citekey = None,
                        scale = EventScale.effective(
                          stated = None,
                          kind = record.kind,
                          hasParent = EventScale.HasParent.lifted(raw = false),
                          placeKind = None,
                          geometryType = record.lat.zip(record.lon).map(_ => "Point")
                        ),
                        scaleStated = Event.ScaleStated.Inferred,
                        tier = Event.Tier.Catalogue,
                        precision = EventPrecision.of(EventPrecision.uncertainty(span, record.plusMinus)),
                        central = record.central,
                        plusMinus = record.plusMinus,
                        datingMethod = record.datingMethod,
                        names = (Event.Names.lifted(Event.Label.rawOf(record.label)) +: record.names).distinct,
                        catalogue = Some(Event.Catalogue.lifted(Event.CatalogueInfo.Id.rawOf(provider))),
                        wikidata = record.wikidata,
                        geometry = record.lat
                          .zip(record.lon)
                          .map((lat, lon) =>
                            Event.Geometry.lifted(s"""{"type":"Point","coordinates":[${Place.Lon.rawOf(lon)},${Place.Lat
                                .rawOf(lat)}]}""")
                          ),
                        creator = Some(EventImportService.importerCreator(provider)),
                        createdAt = None
                      )
                      next = next.copy(
                        events = next.events.updated(eventId, event),
                        catalogueRecords = next.catalogueRecords
                          .updated(eventId, next.catalogueRecords.getOrElse(eventId, Vector.empty) :+ record)
                      )
                    }
                    planned.matched.foreach { (eventId, record) =>
                      val upstreamFields = EventService.upstreamFields(Event.CatalogueRecord.Raw.rawOf(record.raw))
                      val active = next.corrections.filter(c =>
                        Event.Correction.TargetId.rawOf(c.targetId) == Event.Id.rawOf(eventId) &&
                          c.status == Event.Correction.Status.Active
                      )
                      val reconciled: Vector[(Event.Correction, Event.Correction.Outcome, String)] =
                        active.map { c =>
                          val now = upstreamFields.getOrElse(Event.Correction.Field.rawOf(c.field), "null")
                          val outcome = Event.Correction.reconcile(
                            c.value,
                            c.upstreamValue,
                            Event.Correction.UpstreamValue.lifted(now)
                          )
                          (c, outcome, now)
                        }
                      reconciled.foreach { (_, outcome, _) =>
                        outcome match
                          case Event.Correction.Outcome.Keep     => correctionsKept += 1
                          case Event.Correction.Outcome.Retire   => correctionsRetired += 1
                          case Event.Correction.Outcome.Conflict => correctionsConflicts += 1
                      }
                      val byId: Map[Event.Correction.Id, (Event.Correction.Outcome, String)] =
                        reconciled.map((c, outcome, now) => (c.id, (outcome, now))).toMap
                      val refreshedEvent = next.events.get(eventId).map { event =>
                        val refreshed = EventImportService.refreshOf(
                          record,
                          EventImportService.keptOf(reconciled.map((c, outcome, _) => (c.field, outcome, c.value))),
                          event.names,
                          event.wikidata
                        )
                        event.copy(
                          label = refreshed.label,
                          kind = refreshed.kind,
                          timeSpan = refreshed.timeSpan,
                          central = refreshed.central,
                          plusMinus = refreshed.plusMinus,
                          datingMethod = refreshed.datingMethod,
                          historicity = refreshed.historicity,
                          description = refreshed.description,
                          geometry = refreshed.geometry,
                          names = refreshed.names,
                          wikidata = refreshed.wikidata,
                          precision =
                            EventPrecision.of(EventPrecision.uncertainty(refreshed.timeSpan, refreshed.plusMinus))
                        )
                      }
                      next.events.get(eventId).foreach { before =>
                        refreshedEvent.foreach { after =>
                          if EventImportService.refreshChanged(before, after) then updatedCount += 1
                        }
                      }
                      next = next.copy(
                        events = refreshedEvent match
                          case Some(event) => next.events.updated(eventId, event)
                          case None        => next.events,
                        corrections = next.corrections.map { c =>
                          byId.get(c.id) match
                            case Some((outcome, now)) =>
                              c.copy(
                                status = Event.Correction.statusOf(outcome),
                                upstreamNow = Some(Event.Correction.UpstreamNow.lifted(now))
                              )
                            case None => c
                        },
                        catalogueRecords = next.catalogueRecords
                          .updated(eventId, next.catalogueRecords.getOrElse(eventId, Vector.empty) :+ record)
                      )
                    }
                    next
                  }
                val report = EventImportService.Report(
                  provider = request.provider,
                  licence = info.licence,
                  citation = info.citation,
                  dryRun = request.dryRun,
                  records = Count.counted(planned.records.size),
                  kept = Count.counted(planned.kept.size),
                  created = Count.counted(planned.created.size),
                  merged = planned.merged,
                  matched = Count.counted(planned.matched.size),
                  updated = Count.counted(updatedCount),
                  pending = Count.counted(0),
                  failed = Vector.empty,
                  skipped = planned.skipped,
                  byKind = planned.byKind,
                  parts = Count.counted(planned.parts.size),
                  requests = planned.requests,
                  corrections = EventImportService.Report.Corrections(
                    kept = Count.counted(correctionsKept),
                    retired = Count.counted(correctionsRetired),
                    conflicts = Count.counted(correctionsConflicts)
                  ),
                  matchedEvents = planned.matched.map(_._1)
                )
                progress(EventImportService.progressOf(provider, planned, report))
                report
              }
            }
        }

    def rederive(
        request: EventImportService.RederiveRequest,
        progress: EventImportService.Progress -> Unit
    )(using
        creator: Creator
    )(using grant: Granted.CatalogueWrite): Either[Problems, EventImportService.RederiveReport] =
      val stored = storedRecords(request.provider)
      val before = catalogue
      val changedIds = stored.collect { (eventId, record) =>
        before.events.get(eventId) match
          case Some(event) =>
            val refreshed = EventImportService.refreshOf(record, Map.empty, event.names, event.wikidata)
            if event.label != refreshed.label || event.kind != refreshed.kind ||
              event.timeSpan != refreshed.timeSpan || event.central != refreshed.central ||
              event.plusMinus != refreshed.plusMinus || event.datingMethod != refreshed.datingMethod
            then Some(eventId)
            else None
          case None => None
      }.flatten
      var updated = 0
      if !DryRun.rawOf(request.dryRun) then
        val _ = state.updateAndGet { s =>
          stored.foldLeft(s) { (next, pair) =>
            val (eventId, record) = pair
            next.events.get(eventId) match
              case Some(event) =>
                val upstreamFields = EventService.upstreamFields(Event.CatalogueRecord.Raw.rawOf(record.raw))
                val active = next.corrections.filter(c =>
                  Event.Correction.TargetId.rawOf(c.targetId) == Event.Id.rawOf(eventId) &&
                    c.status == Event.Correction.Status.Active
                )
                val reconciled = active.map { c =>
                  val now = upstreamFields.getOrElse(Event.Correction.Field.rawOf(c.field), "null")
                  val outcome = Event.Correction.reconcile(
                    c.value,
                    c.upstreamValue,
                    Event.Correction.UpstreamValue.lifted(now)
                  )
                  (c, outcome, now)
                }
                val byId = reconciled.map((c, outcome, now) => (c.id, (outcome, now))).toMap
                val refreshed = EventImportService.refreshOf(
                  record,
                  EventImportService.keptOf(reconciled.map((c, outcome, _) => (c.field, outcome, c.value))),
                  event.names,
                  event.wikidata
                )
                val refreshedEvent = event.copy(
                  label = refreshed.label,
                  kind = refreshed.kind,
                  timeSpan = refreshed.timeSpan,
                  central = refreshed.central,
                  plusMinus = refreshed.plusMinus,
                  datingMethod = refreshed.datingMethod,
                  historicity = refreshed.historicity,
                  description = refreshed.description,
                  geometry = refreshed.geometry,
                  names = refreshed.names,
                  wikidata = refreshed.wikidata,
                  precision = EventPrecision.of(EventPrecision.uncertainty(refreshed.timeSpan, refreshed.plusMinus))
                )
                if changedIds.contains(eventId) then updated += 1
                next.copy(
                  events = next.events.updated(eventId, refreshedEvent),
                  corrections = next.corrections.map { c =>
                    byId.get(c.id) match
                      case Some((outcome, now)) =>
                        c.copy(
                          status = Event.Correction.statusOf(outcome),
                          upstreamNow = Some(Event.Correction.UpstreamNow.lifted(now))
                        )
                      case None => c
                  }
                )
              case None => next
          }
        }
      val report = EventImportService.RederiveReport(
        providers = request.provider.toVector,
        records = Count.counted(stored.size),
        changed = Count.counted(changedIds.size),
        updated = Count.counted(updated),
        corrections = EventImportService.Report.Corrections(
          kept = Count.counted(0),
          retired = Count.counted(0),
          conflicts = Count.counted(0)
        ),
        examples = changedIds.map(id => EventImportService.RederiveReport.Example.lifted(s"$id re-derived"))
      )
      progress(EventImportService.Progress.lifted(s"re-derived ${stored.size} record(s), $updated updated"))
      Right(report)

    def candidates(
        request: EventImportService.CandidatesRequest,
        progress: EventImportService.Progress -> Unit
    )(using
        creator: Creator
    )(using
        read: Granted.CatalogueRead,
        write: Granted.CatalogueWrite
    ): Either[Problems, EventImportService.CandidatesReport] =
      for
        ids <- links.eventsToCheck(request.all, request.event, request.limit.map(Request.Limit.rawOf), sources)
        worked <- ids.foldLeft(Right((0, 0)): Either[Problems, (Int, Int)]) { (acc, id) =>
          acc.flatMap { (events, cands) =>
            links.recompute(id).map(found => (events + 1, cands + found.candidates.size))
          }
        }
      yield
        val (computed, listed) = worked
        val report = EventImportService.CandidatesReport(
          events = Count.counted(ids.size),
          computed = Count.counted(computed),
          candidates = Count.counted(listed)
        )
        progress(
          EventImportService.Progress.lifted(s"computed candidates for ${ids.size} event(s), $listed candidate(s)")
        )
        report
