package com.histmersion
package domain.catalogue.events

import api.catalogue.events.{Event as WireEvent, EventsOperations}
import api.catalogue.places.Place as WirePlace
import api.jobs.{EventCandidatesReport, EventImportReport, EventRederiveReport, EventReports, JobDetail, JobInfo}
import api.kernel.Markdown
import api.kernel.creator.Creation
import api.kernel.problem.Problem as WireProblem
import api.kernel.time.Year as WireYear
import domain.catalogue.gazetteer.{CatalogueJobs, RawText}
import domain.catalogue.places.{Place, PlaceScopeService}
import domain.kernel.creator.Creator
import domain.kernel.grant.Granted
import domain.kernel.principal.Principal
import domain.kernel.problem.Problems
import domain.kernel.time.{Period, Year}
import kernel.Newtype
import kernel.boundary.text.Show.shown
import util.jobs.{Job, JobService}
import util.jobs.verified.Stage
import util.nonempty.NonEmptyVector

import com.github.plokhotnyuk.jsoniter_scala.core.{readFromString, writeToString}
import hearth.kindlings.jsoniterderivation.KindlingsJsonValueCodec
import hearth.kindlings.optics.syntax.*
import io.github.iltotore.iron.constraint.any.Pure
import io.scalaland.chimney.dsl.*

import scala.caps.SharedCapability
import scala.util.Try

final class EventsControllers(
    events: EventService,
    placeScope: PlaceScopeService,
    limits: EventsControllers.Limits
):
  import EventsControllers.*

  def markdown[I, O](operation: EventsOperations[I, O], input: I, answer: O): Markdown = operation match
    case EventsOperations.Events =>
      answer.markdownList(Some(WireEvent.Page.FullSetMax.lift.carried(limits.fullSetMax)))
    case EventsOperations.Geo | EventsOperations.Show | EventsOperations.Corrections | EventsOperations.Catalogues |
        EventsOperations.Leads | EventsOperations.Put | EventsOperations.Patch | EventsOperations.Rename |
        EventsOperations.Delete | EventsOperations.Import | EventsOperations.Rederive | EventsOperations.Candidates =>
      EventsOperations.markdown(operation, input, answer)

  private def queryOf(input: EventsOperations.ListInput): Either[Problems, Event.Query] =
    val (q, tags, places, from, to, limit, offset, title, text, kind, historicity, placeId, tier, context, area) =
      input
    for
      fromYear <- yearOf(from)
      toYear <- yearOf(to)
      asked = Event
        .Query(
          filter = Event.Query.Filter(
            q = q.map(v => Event.Query.Filter.Q.lifted(v.shown)),
            tags = tags.map(t => Event.Query.Filter.Tags.lifted(t.shown)),
            places = places.map(p => Event.Query.Filter.Places.lifted(p.shown)),
            from = fromYear,
            to = toYear,
            title = title.map(t => Event.Query.Filter.Title.lifted(t.shown)),
            limit = Some(Event.Query.Filter.Limit.lifted(page(limits, limit.map(l => l.shown.toInt), limits.pageSize))),
            offset = Some(Event.Query.Filter.Offset.lifted(offset.map(o => o.shown.toInt).getOrElse(0)))
          ),
          text = text.map(t => Event.Query.Text.lifted(t.shown)),
          kind = kind.map(k => Event.Query.Kind.lifted(k.shown)),
          historicity = historicity.map(h => Event.Query.Historicity.lifted(h.shown)),
          placeId = placeId.map(p => Place.Id.lift.carried(p)),
          tier = tier.map(t => Event.Query.Tier.lifted(t.shown)),
          context = if context.contains(true) then Event.Query.Context.On else Event.Query.Context.Off,
          area = area.flatMap(a => Event.Query.Area.parse(Event.Query.Area.Raw.lifted(a.shown)))
        )
        .normalized
      scope <- placeScope.scopeOf(
        asked.filter.places.map(p => Place.Id.lift.carried(p)),
        periodOf(asked.filter.from, asked.filter.to)
      )
      named <- placeScope.named(asked.filter.places.map(p => Place.Name.Value.lift.carried(p)))
    yield asked
      .modify(_.scope)
      .setTo(scope)
      .modify(_.filter.namedPlaces)
      .setTo(named)

  def list(input: EventsOperations.ListInput)(using granted: Granted.CatalogueRead): Either[Problems, WireEvent.Page] =
    for
      asked <- queryOf(input)
      found <- events.list(asked)
    yield wirePage(found)

  def show(id: WireEvent.Id)(using granted: Granted.CatalogueRead): Either[Problems, WireEvent.Entry] =
    events.get(Event.Id.lift.carried(id)).flatMap {
      case Some(entry) => Right(wireEntry(entry))
      case None        => Left(NonEmptyVector.one(Event.Problem.Missing(Event.Id.lift.carried(id))))
    }

  def geo(
      input: EventsOperations.ListInput
  )(using granted: Granted.CatalogueRead): Either[Problems, WireEvent.Geo.List] =
    for
      asked <- queryOf(input)
      found <- events.geo(
        asked,
        limit = Event.Geo.Limit.lift.carried(limits.mapLimit),
        tolerance =
          EventService.GeoTolerance.lifted(EventsControllers.Limits.OutlineTolerance.rawOf(limits.outlineTolerance))
      )
    yield wireGeoList(found)

  def corrections(
      event: Option[WireEvent.Id],
      status: Option[EventsOperations.Status],
      limit: Option[EventsOperations.Limit],
      offset: Option[EventsOperations.Offset]
  )(using granted: Granted.CatalogueRead): Either[Problems, WireEvent.Correction.Page] =
    for
      parsed <- status match
        case None    => Right(None)
        case Some(s) =>
          Event.Correction.Status.parse(Event.Correction.Status.Raw.lifted(s.shown)) match
            case Some(found) => Right(Some(found))
            case None        =>
              Left(
                NonEmptyVector.one(
                  Event.Problem.UnknownStatus(
                    Event.Malformed.lifted(s.shown),
                    Event.Correction.Status.known.map(r => Event.Malformed.lifted(Event.Correction.Status.Raw.rawOf(r)))
                  )
                )
              )
      found <- events.corrections(
        status = parsed,
        event = event.map(e => Event.Id.lift.carried(e)),
        limit = EventService.Limit.lifted(page(limits, limit.map(l => l.shown.toInt), limits.correctionsPageSize)),
        offset = EventService.Offset.counted(offset.map(o => o.shown.toInt).getOrElse(0))
      )
    yield wireCorrectionPage(found)

  def catalogues()(using granted: Granted.CatalogueRead): Either[Problems, Vector[WireEvent.CatalogueInfo]] =
    events.catalogues.map(_.map(wireCatalogue))

  def leads(
      input: EventsOperations.ListInput
  )(using granted: Granted.CatalogueRead): Either[Problems, WireEvent.Lead.Page] =
    for
      asked <- queryOf(input)
      found <- events.leads(
        asked,
        km = EventService.Tolerance.Km.lift.carried(limits.leadsKm),
        years = EventService.Tolerance.Years.lift.carried(limits.leadsYears),
        limit = asked.filter.limit.fold(EventService.Limit.lifted(page(limits, None, limits.pageSize)))(value =>
          EventService.Limit.lift.carried(value)
        ),
        offset =
          asked.filter.offset.fold(EventService.Offset.counted(0))(value => EventService.Offset.lift.carried(value))
      )
    yield wireLeadPage(found)

  def put(input: (WireEvent.Id, WireEvent.Put))(using
      granted: Granted.CatalogueWrite
  ): Either[Problems, WireEvent.Entry] =
    val (id, body) = input
    for
      scale <- scaleOf(body.scale)
      in <- putOf(Event.Id.lift.carried(id), body, scale)
      entry <- events.put(Event.Id.lift.carried(id), in)(using creator(granted.principal))(using granted)
    yield wireEntry(entry)

  def patch(input: (WireEvent.Id, WireEvent.Patch))(using
      granted: Granted.CatalogueWrite
  ): Either[Problems, WireEvent.Entry] =
    val (id, body) = input
    for
      scale <- scaleOf(body.scale)
      in <- patchOf(Event.Id.lift.carried(id), body, scale)
      entry <- events.patch(Event.Id.lift.carried(id), in)(using creator(granted.principal))(using granted)
    yield wireEntry(entry)

  def rename(input: (WireEvent.Id, WireEvent.RenameBody))(using
      granted: Granted.CatalogueWrite
  ): Either[Problems, WireEvent.Renamed] =
    val (id, body) = input
    events
      .rename(Event.Id.lift.carried(id), Event.Id.lift.carried(body.to))(using granted)
      .map((from, to) =>
        WireEvent.Renamed(
          entity = WireEvent.Entity.lift.carried(RawText.lifted("event")),
          from = WireEvent.Id.lift.carried(from),
          to = WireEvent.Id.lift.carried(to),
          rewritten = Vector.empty
        )
      )

  def delete(id: WireEvent.Id)(using granted: Granted.CatalogueWrite): Either[Problems, WireEvent.Deleted] =
    events.delete(Event.Id.lift.carried(id))(using granted).map { had =>
      WireEvent.Deleted(id = id, deleted = WireEvent.Deleted.Flag.lift.carried(EventImportService.DryRun.lifted(had)))
    }

  def importJob(body: WireEvent.ImportRequest, writes: EventsControllers.Writes)(using
      read: Granted.CatalogueRead,
      granted: Granted.CatalogueWrite
  ): Either[Problems, JobInfo] =
    for
      provider <- providerOf(body.provider)
      title <- titleOf(provider)
      job <- startEventJob(
        writes,
        kind = JobInfo.Kind.EventsImport,
        subject = title.map(t => s"$t events"),
        request = Some(writeToString(body)(using summon[KindlingsJsonValueCodec[WireEvent.ImportRequest]]))
      )(using creator(granted.principal))
    yield wireJob(job)

  def rederiveJob(body: WireEvent.RederiveRequest, writes: EventsControllers.Writes)(using
      read: Granted.CatalogueRead,
      granted: Granted.CatalogueWrite
  ): Either[Problems, JobInfo] =
    for
      provider <- body.provider
        .map(providerOf(_))
        .fold[Either[Problems, Option[Event.CatalogueInfo.Id]]](Right(None))(_.map(Some(_)))
      title <- provider
        .map(titleOf(_))
        .getOrElse(Right(None))
      subject = title.getOrElse("every catalogue's events")
      job <- startEventJob(
        writes,
        kind = JobInfo.Kind.EventsRederive,
        subject = Some(subject),
        request = Some(writeToString(body)(using summon[KindlingsJsonValueCodec[WireEvent.RederiveRequest]]))
      )(using creator(granted.principal))
    yield wireJob(job)

  def candidatesJob(body: WireEvent.CandidatesRequest, writes: EventsControllers.Writes)(using
      granted: Granted.CatalogueWrite
  ): Either[Problems, JobInfo] =
    for
      request <- candidatesRequestOf(body)
      subject = request.event.fold("the events not checked yet")(id => s"candidates of ${Event.Id.rawOf(id)}")
      job <- startEventJob(
        writes,
        kind = JobInfo.Kind.EventsCandidates,
        subject = Some(subject),
        request = Some(writeToString(body)(using summon[KindlingsJsonValueCodec[WireEvent.CandidatesRequest]]))
      )(using creator(granted.principal))
    yield wireJob(job)

  private def creator(principal: Principal): Creator = principal match
    case Principal.Anonymous => Creator.Unattributed(Creator.Surface.Internal)
    case Principal.Person(_) => Creator.Manual(Creator.Part.Unrecorded)
    case Principal.Local     => Creator.Unattributed(Creator.Surface.Rest)

  private def scaleOf(raw: Option[WireEvent.Scale]): Either[Problems, Option[Event.Scale]] =
    raw match
      case None        => Right(None)
      case Some(value) =>
        val text = value.shown.trim
        if text.equalsIgnoreCase("auto") then Right(None)
        else
          EventScale.parse(EventScale.Raw.lifted(text)) match
            case Some(found) => Right(Some(found))
            case None        =>
              Left(
                NonEmptyVector.one(
                  Event.Problem.UnknownScale(
                    Event.Malformed.lifted(text),
                    Vector("local", "regional", "auto").map(Event.Malformed.lifted)
                  )
                )
              )

  private def timeSpanOf(asked: Option[WireEvent.TimeSpan]): Either[Problems, Event.TimeSpan] =
    asked match
      case None        => Right(Event.TimeSpan())
      case Some(value) =>
        for
          notBefore <- yearOf(value.notBefore)
          beginBy <- yearOf(value.beginBy)
          endFrom <- yearOf(value.endFrom)
          notAfter <- yearOf(value.notAfter)
        yield Event.TimeSpan(notBefore = notBefore, beginBy = beginBy, endFrom = endFrom, notAfter = notAfter)

  private def datingOf(id: Event.Id, d: WireEvent.Dating): Either[Problems, Event.Dating] =
    timeSpanOf(Some(d.timeSpan)).map { span =>
      Event.Dating(
        eventId = id,
        citekey = Event.Citekey.lift.carried(d.citekey),
        timeSpan = span,
        method = d.method.map(m => Event.Dating.Method.lift.carried(m)),
        note = d.note.map(n => Event.Dating.Note.lift.carried(n))
      )
    }

  private def allOf[A](results: Vector[Either[Problems, A]]): Either[Problems, Vector[A]] =
    results.foldLeft(Right(Vector.empty[A]): Either[Problems, Vector[A]]) { (acc, result) =>
      acc.flatMap(values => result.map(values :+ _))
    }

  private def putOf(id: Event.Id, body: WireEvent.Put, scale: Option[Event.Scale]): Either[Problems, Event.Put] =
    for
      span <- timeSpanOf(body.timeSpan)
      datings <- allOf(body.datings.getOrElse(Vector.empty).map(datingOf(id, _)))
    yield Event.Put(
      label = Event.Label.lift.carried(body.label),
      kind = body.kind.map(k => Event.Kind.lift.carried(k)).getOrElse(Event.Kind.lifted("event")),
      timeSpan = span,
      historicity = body.historicity.map(h => Event.Historicity.lift.carried(h)).getOrElse(Event.Historicity.Attested),
      geometry = body.geometry.map(g => Event.Geometry.lift.carried(g)),
      placeId = body.placeId.map(p => Place.Id.lift.carried(p)),
      parentId = body.parentId.map(p => Event.Id.lift.carried(p)),
      description = body.description.map(d => Event.Description.lift.carried(d)),
      citekey = body.citekey.map(c => Event.Citekey.lift.carried(c)),
      scale = scale,
      datings = datings,
      edges = body.edges
        .getOrElse(Vector.empty)
        .map(e =>
          Event.Edge(
            srcId = Event.Id.lift.carried(e.srcId),
            dstId = Event.Id.lift.carried(e.dstId),
            kind = Event.Edge.Kind.lift.carried(e.kind),
            citekey = Event.Citekey.lift.carried(e.citekey),
            note = e.note.map(n => Event.Edge.Note.lift.carried(n))
          )
        ),
      participants = body.participants
        .getOrElse(Vector.empty)
        .map(p =>
          Event.Participant(
            eventId = id,
            actor = Event.Participant.Actor.lift.carried(p.actor),
            role = Event.Participant.Role.lift.carried(p.role),
            citekey = p.citekey.map(c => Event.Citekey.lift.carried(c))
          )
        )
    )

  private def patchOf(
      id: Event.Id,
      body: WireEvent.Patch,
      scale: Option[Event.Scale]
  ): Either[Problems, Event.Patch] =
    for
      span <- body.timeSpan.fold[Either[Problems, Option[Event.TimeSpan]]](Right(None))(ts =>
        timeSpanOf(Some(ts)).map(Some(_))
      )
      datings <- body.datings.fold[Either[Problems, Option[Vector[Event.Dating]]]](Right(None))(ds =>
        allOf(ds.map(datingOf(id, _))).map(Some(_))
      )
    yield Event.Patch(
      label = body.label.map(l => Event.Label.lift.carried(l)),
      kind = body.kind.map(k => Event.Kind.lift.carried(k)),
      timeSpan = span,
      historicity = body.historicity.map(h => Event.Historicity.lift.carried(h)),
      geometry = body.geometry.map(g => Event.Geometry.lift.carried(g)),
      placeId = body.placeId.map(p => Place.Id.lift.carried(p)),
      parentId = body.parentId.map(p => Event.Id.lift.carried(p)),
      description = body.description.map(d => Event.Description.lift.carried(d)),
      citekey = body.citekey.map(c => Event.Citekey.lift.carried(c)),
      scale = scale,
      wikidata = body.wikidata.map(w => Event.Wikidata.lift.carried(w)),
      datings = datings,
      edges = body.edges.map(es =>
        es.map(e =>
          Event.Edge(
            srcId = Event.Id.lift.carried(e.srcId),
            dstId = Event.Id.lift.carried(e.dstId),
            kind = Event.Edge.Kind.lift.carried(e.kind),
            citekey = Event.Citekey.lift.carried(e.citekey),
            note = e.note.map(n => Event.Edge.Note.lift.carried(n))
          )
        )
      ),
      participants = body.participants.map(ps =>
        ps.map(p =>
          Event.Participant(
            eventId = id,
            actor = Event.Participant.Actor.lift.carried(p.actor),
            role = Event.Participant.Role.lift.carried(p.role),
            citekey = p.citekey.map(c => Event.Citekey.lift.carried(c))
          )
        )
      )
    )

  private def catalogueOf(raw: WireEvent.Provider)(using
      granted: Granted.CatalogueRead
  ): Either[Problems, Option[Event.CatalogueInfo]] =
    val id = Event.CatalogueInfo.Id.lift.carried(raw)
    events.catalogues.map(_.find(c => Event.CatalogueInfo.Id.rawOf(c.id) == Event.CatalogueInfo.Id.rawOf(id)))

  private def providerOf(raw: WireEvent.Provider)(using
      granted: Granted.CatalogueRead
  ): Either[Problems, Event.CatalogueInfo.Id] =
    val id = Event.CatalogueInfo.Id.lift.carried(raw)
    catalogueOf(raw).flatMap {
      case Some(_) => Right(id)
      case None    => Left(NonEmptyVector.one(Event.Problem.Missing(Event.Id.lifted(Event.CatalogueInfo.Id.rawOf(id)))))
    }

  private def titleOf(provider: Event.CatalogueInfo.Id)(using
      granted: Granted.CatalogueRead
  ): Either[Problems, Option[String]] =
    events.catalogues.map(
      _.find(c => Event.CatalogueInfo.Id.rawOf(c.id) == Event.CatalogueInfo.Id.rawOf(provider)).map(c =>
        Event.CatalogueInfo.Title.rawOf(c.title)
      )
    )

  private def startEventJob(
      writes: EventsControllers.Writes,
      kind: JobInfo.Kind,
      subject: Option[String],
      request: Option[String]
  )(using creator: Creator): Either[Problems, Job] =
    val detail = JobDetail(
      about = None,
      basemap = None,
      eventImport = None,
      eventRederive = None,
      events = subject.map(s => JobDetail.Raw.lift.carried(RawText.lifted(s))),
      init = None,
      media = None,
      planHash = None,
      recheck = None,
      skippedPeriodCount = JobDetail.SkippedCount.lift.carried(EventImportService.Count.counted(0)),
      skippedPeriods = Vector.empty,
      vacuum = None
    )
    for job <- writes.jobs.create(
        kind = Job.Kind.lift.carried(kind),
        creator = creator,
        detail = Some(Job.Detail.lift.carried(RawText.lifted(writeToString(detail)(using detailCodec))))
      )
    yield
      writes.runner.enqueue(job.id, request.map(RawText.lifted))
      job

  private def detailCodec: KindlingsJsonValueCodec[JobDetail] = summon[KindlingsJsonValueCodec[JobDetail]]

object EventsControllers:
  final case class Writes(
      imports: EventImportService,
      jobs: JobService,
      runner: CatalogueJobs^
  ) extends SharedCapability

  private[catalogue] def requestOf(body: WireEvent.ImportRequest): Either[Problems, EventImportService.Request] =
    for
      from <- yearOf(body.from)
      to <- yearOf(body.to)
    yield EventImportService.Request(
      provider = Event.CatalogueInfo.Id.lift.carried(body.provider),
      dryRun = EventImportService.DryRun.lifted(body.dryRun.shown.toBoolean),
      from = from,
      to = to,
      limit = body.limit.map(l => EventImportService.Request.Limit.lifted(l.shown.toInt)),
      bbox = body.bbox.map(b => EventImportService.Request.Bbox.lifted(b.shown)),
      minVei = body.minVei.map(v => EventImportService.Request.MinVei.lifted(v.shown.toInt)),
      minMagnitude = body.minMagnitude.map(m => EventImportService.Request.MinMagnitude.lifted(m.shown.toDouble)),
      refresh = EventImportService.DryRun.lifted(body.refresh.shown.toBoolean)
    )

  private[catalogue] def rederiveRequestOf(
      body: WireEvent.RederiveRequest
  ): Either[Problems, EventImportService.RederiveRequest] =
    Right(
      EventImportService.RederiveRequest(
        provider = body.provider.map(p => Event.CatalogueInfo.Id.lift.carried(p)),
        dryRun = EventImportService.DryRun.lifted(body.dryRun.shown.toBoolean)
      )
    )

  private[catalogue] def candidatesRequestOf(
      body: WireEvent.CandidatesRequest
  ): Either[Problems, EventImportService.CandidatesRequest] =
    Right(
      EventImportService.CandidatesRequest(
        all = EventImportService.All.lifted(body.all.shown.toBoolean),
        event = body.event.map(e => Event.Id.lift.carried(e)),
        limit = body.limit.map(l => EventImportService.Request.Limit.lifted(l.shown.toInt))
      )
    )

  private def countOf(value: EventImportService.Count): EventReports.Count =
    EventReports.Count.lift.carried(value)

  private def skippedNOf(value: EventImportService.Report.Skipped.N): EventReports.Count =
    EventReports.Count.lift.carried(value)

  private def byKindNOf(value: EventImportService.Report.ByKind.N): EventReports.Count =
    EventReports.Count.lift.carried(value)

  private[catalogue] def wireImportReport(report: EventImportService.Report): EventImportReport =
    EventImportReport(
      provider = EventReports.Provider.lift.carried(report.provider),
      licence = EventReports.Licence.lift.carried(report.licence),
      citation = EventReports.Citation.lift.carried(report.citation),
      dryRun = EventReports.DryRun.lift.carried(report.dryRun),
      records = countOf(report.records),
      kept = countOf(report.kept),
      created = countOf(report.created),
      merged = countOf(report.merged),
      matched = countOf(report.matched),
      updated = countOf(report.updated),
      pending = countOf(report.pending),
      failed = report.failed.map(f => EventReports.Text.lift.carried(f)),
      skipped = report.skipped.map(s =>
        EventReports.Skipped(
          key = EventReports.Text.lift.carried(s.key),
          n = skippedNOf(s.n)
        )
      ),
      byKind = report.byKind.map(b =>
        EventReports.ByKind(
          key = EventReports.Text.lift.carried(b.key),
          n = byKindNOf(b.n)
        )
      ),
      parts = countOf(report.parts),
      requests = countOf(report.requests),
      corrections = EventReports.Corrections(
        kept = countOf(report.corrections.kept),
        retired = countOf(report.corrections.retired),
        conflicts = countOf(report.corrections.conflicts)
      ),
      matchedEvents = report.matchedEvents.map(id => EventReports.EventId.lift.carried(id))
    )

  private[catalogue] def wireRederiveReport(report: EventImportService.RederiveReport): EventRederiveReport =
    EventRederiveReport(
      providers = report.providers.map(p => EventReports.Provider.lift.carried(p)),
      records = countOf(report.records),
      changed = countOf(report.changed),
      updated = countOf(report.updated),
      corrections = EventReports.Corrections(
        kept = countOf(report.corrections.kept),
        retired = countOf(report.corrections.retired),
        conflicts = countOf(report.corrections.conflicts)
      ),
      examples = report.examples.map(e => EventReports.Text.lift.carried(e))
    )

  private[catalogue] def wireCandidatesReport(
      report: EventImportService.CandidatesReport
  ): EventCandidatesReport =
    EventCandidatesReport(
      events = countOf(report.events),
      computed = countOf(report.computed),
      candidates = countOf(report.candidates)
    )

  private[catalogue] def wireJob(job: Job): JobInfo =
    JobInfo(
      id = JobInfo.Id.lift.carried(RawText.lifted(job.id.shown)),
      kind = JobInfo.Kind.lift.carried(RawText.lifted(job.kind.shown)),
      status = JobInfo.Status.lift.carried(RawText.lifted(stageWire(job.stage))),
      citekey = None,
      progress = job.progress.map(note => JobInfo.Progress.lift.carried(RawText.lifted(note.shown))),
      problems = job.problems.map(entries =>
        entries.map(entry =>
          WireProblem(
            group = WireProblem.Group.lift.carried(RawText.lifted(entry.group.shown)),
            `case` = WireProblem.Case.lift.carried(RawText.lifted(entry.`case`.shown)),
            text = WireProblem.Text.lift.carried(RawText.lifted(entry.text.shown))
          )
        )
      ),
      sha256 = None,
      createdAt = JobInfo.CreatedAt.lift.carried(RawText.lifted(job.created.shown)),
      updatedAt = JobInfo.UpdatedAt.lift.carried(RawText.lifted(job.updated.shown)),
      acquireItem = None,
      detail = job.detail.flatMap(raw =>
        Try(readFromString[JobDetail](raw.shown)(using summon[KindlingsJsonValueCodec[JobDetail]])).toOption
      )
    )

  private def stageWire(stage: Stage): String = stage match
    case Stage.Queued    => "queued"
    case Stage.Running   => "running"
    case Stage.Paused    => "paused"
    case Stage.Done      => "done"
    case Stage.Failed    => "failed"
    case Stage.Cancelled => "cancelled"

  final case class Limits(
      pageSize: Limits.PageSize,
      correctionsPageSize: Limits.PageSize,
      maxPage: Limits.MaxPage,
      fullSetMax: Limits.FullSetMax,
      mapLimit: Limits.MapLimit,
      outlineTolerance: Limits.OutlineTolerance,
      leadsKm: Limits.LeadsKm,
      leadsYears: Limits.LeadsYears
  )

  object Limits:
    type PageSize = PageSize.T
    object PageSize extends Newtype[Int, Pure]:
      private[events] def rawOf(value: PageSize): Int = unwrap(value)

    type MaxPage = MaxPage.T
    object MaxPage extends Newtype[Int, Pure]:
      private[events] def rawOf(value: MaxPage): Int = unwrap(value)

    type FullSetMax = FullSetMax.T
    object FullSetMax extends Newtype[Int, Pure]

    type MapLimit = MapLimit.T
    object MapLimit extends Newtype[Int, Pure]

    type OutlineTolerance = OutlineTolerance.T
    object OutlineTolerance extends Newtype[Double, Pure]:
      private[events] def rawOf(value: OutlineTolerance): Double = unwrap(value)

    type LeadsKm = LeadsKm.T
    object LeadsKm extends Newtype[Double, Pure]

    type LeadsYears = LeadsYears.T
    object LeadsYears extends Newtype[Long, Pure]

  private def page(limits: Limits, asked: Option[Int], defaultSize: Limits.PageSize): Int =
    asked
      .filter(_ > 0)
      .getOrElse(Limits.PageSize.rawOf(defaultSize).max(1))
      .min(Limits.MaxPage.rawOf(limits.maxPage).max(1))

  private def yearOf(value: Option[WireYear]): Either[Problems, Option[Year]] =
    value match
      case None       => Right(None)
      case Some(read) =>
        Year.lift
          .parsed(read)
          .map(Some(_))
          .left
          .map(refusal =>
            NonEmptyVector.one(
              Event.Problem.MalformedYear(
                Event.Malformed.lifted(s"${read.shown}: ${refusal.reason.text}")
              )
            )
          )

  private def periodOf(from: Option[Year], to: Option[Year]): Option[Period] =
    (from, to) match
      case (Some(a), Some(b)) => Period.from(start = a, end = b).toOption
      case _                  => None

  def wireTimeSpan(ts: Event.TimeSpan): WireEvent.TimeSpan =
    WireEvent.TimeSpan(
      notBefore = ts.notBefore.map(WireYear.lift.carried(_)),
      beginBy = ts.beginBy.map(WireYear.lift.carried(_)),
      endFrom = ts.endFrom.map(WireYear.lift.carried(_)),
      notAfter = ts.notAfter.map(WireYear.lift.carried(_))
    )

  def wireSummary(e: Event): WireEvent.Summary =
    WireEvent.Summary(
      id = WireEvent.Id.lift.carried(e.id),
      label = WireEvent.Label.lift.carried(e.label),
      kind = WireEvent.Kind.lift.carried(e.kind),
      timeSpan = wireTimeSpan(e.timeSpan),
      historicity = WireEvent.Historicity.lift.carried(e.historicity),
      placeId = e.placeId.map(WirePlace.Id.lift.carried(_)),
      parentId = e.parentId.map(WireEvent.Id.lift.carried(_)),
      description = e.description.map(WireEvent.Description.lift.carried(_)),
      citekey = e.citekey.map(WireEvent.Citekey.lift.carried(_)),
      scale = WireEvent.Scale.lift.carried(e.scale),
      scaleStated = if e.scaleStated == Event.ScaleStated.Stated then WireEvent.ScaleStated(literal = true)
      else WireEvent.ScaleStated(literal = false),
      tier = WireEvent.Tier.lift.carried(e.tier),
      precision = WireEvent.Precision.lift.carried(e.precision),
      central = e.central.map(WireEvent.Central.lift.carried(_)),
      plusMinus = e.plusMinus.map(WireEvent.PlusMinus.lift.carried(_)),
      datingMethod = e.datingMethod.map(WireEvent.DatingMethod.lift.carried(_))
    )

  def wirePage(page: Event.Page): WireEvent.Page =
    WireEvent.Page(
      total = WireEvent.Page.Total.lift.carried(page.total),
      events = page.events.map(wireSummary),
      offset = WireEvent.Page.Offset.lift.carried(page.offset),
      next = page.next.map(WireEvent.Page.Offset.lift.carried(_))
    )

  def wireDating(d: Event.Dating): WireEvent.Dating =
    WireEvent.Dating(
      eventId = WireEvent.Id.lift.carried(d.eventId),
      citekey = WireEvent.Citekey.lift.carried(d.citekey),
      timeSpan = wireTimeSpan(d.timeSpan),
      method = d.method.map(WireEvent.Method.lift.carried(_)),
      note = d.note.map(WireEvent.Note.lift.carried(_))
    )

  def wireEdge(e: Event.Edge): WireEvent.Edge =
    WireEvent.Edge(
      srcId = WireEvent.Id.lift.carried(e.srcId),
      dstId = WireEvent.Id.lift.carried(e.dstId),
      kind = WireEvent.EdgeKind.lift.carried(e.kind),
      citekey = WireEvent.Citekey.lift.carried(e.citekey),
      note = e.note.map(WireEvent.Note.lift.carried(_))
    )

  def wireParticipant(p: Event.Participant): WireEvent.Participant =
    WireEvent.Participant(
      eventId = WireEvent.Id.lift.carried(p.eventId),
      actor = WireEvent.Actor.lift.carried(p.actor),
      role = WireEvent.Role.lift.carried(p.role),
      citekey = p.citekey.map(WireEvent.Citekey.lift.carried(_))
    )

  def wireSourceRef(s: Event.SourceRef): WireEvent.SourceRef =
    WireEvent.SourceRef(
      citekey = WireEvent.Citekey.lift.carried(s.citekey),
      title = s.title.map(WireEvent.SourceRefTitle.lift.carried(_)),
      year = s.year.map(WireYear.lift.carried(_)),
      via = WireEvent.Via.lift.carried(s.via),
      quote = s.quote.map(WireEvent.Quote.lift.carried(_))
    )

  def wireFindingRef(f: Event.FindingRef): WireEvent.FindingRef =
    WireEvent.FindingRef(
      id = WireEvent.Id.lift.carried(f.id),
      citekey = WireEvent.Citekey.lift.carried(f.citekey),
      claim = WireEvent.Claim.lift.carried(f.claim),
      km = WireEvent.Km.lift.carried(f.km),
      yearGap = WireEvent.YearGap.lift.carried(f.yearGap),
      periodStart = f.periodStart.map(WireYear.lift.carried(_)),
      periodEnd = f.periodEnd.map(WireYear.lift.carried(_))
    )

  def wireCandidate(c: Event.Candidate): WireEvent.Candidate =
    WireEvent.Candidate(
      eventId = WireEvent.Id.lift.carried(c.eventId),
      citekey = WireEvent.Citekey.lift.carried(c.citekey),
      score = WireEvent.Score.lift.carried(c.score),
      status = c.status match
        case Event.Candidate.Status.Proposed  => WireEvent.CandidateStatus("proposed")
        case Event.Candidate.Status.Confirmed => WireEvent.CandidateStatus("confirmed")
        case Event.Candidate.Status.Rejected  => WireEvent.CandidateStatus("rejected"),
      findings = c.findings.map(WireEvent.Finding.lift.carried(_)),
      passages = c.passages.map(wirePassage),
      reasons = c.reasons.map(WireEvent.Reason.lift.carried(_)),
      title = c.title.map(WireEvent.CandidateTitle.lift.carried(_))
    )

  private def wirePassage(passage: Event.Candidate.Passage): WireEvent.Passage =
    WireEvent.Passage(
      name = WireEvent.Passage.Name.lift.carried(passage.name),
      quote = WireEvent.Passage.Quote.lift.carried(passage.quote),
      start = WireEvent.Passage.Start.lift.carried(passage.start),
      end = WireEvent.Passage.End.lift.carried(passage.end),
      context = WireEvent.Passage.Context.lift.carried(passage.context)
    )

  def wireCorrection(c: Event.Correction): WireEvent.Correction =
    WireEvent.Correction(
      id = WireEvent.CorrectionId.lift.carried(c.id),
      targetKind = WireEvent.TargetKind.lift.carried(c.targetKind),
      targetId = WireEvent.TargetId.lift.carried(c.targetId),
      field = WireEvent.Field.lift.carried(c.field),
      value = WireEvent.Value.lift.carried(c.value),
      upstreamValue = WireEvent.UpstreamValue.lift.carried(c.upstreamValue),
      status = statusWire(c.status),
      upstream = c.upstream.map(WireEvent.Upstream.lift.carried(_)),
      upstreamNow = c.upstreamNow.map(WireEvent.UpstreamNow.lift.carried(_)),
      label = c.label.map(WireEvent.CorrectionLabel.lift.carried(_)),
      createdAt = WireEvent.CreatedAt.lift.carried(c.createdAt),
      checkedAt = c.checkedAt.map(WireEvent.CheckedAt.lift.carried(_))
    )

  def wireCorrectionPage(page: Event.Correction.Page): WireEvent.Correction.Page =
    WireEvent.Correction.Page(
      total = WireEvent.Correction.Page.Total.lift.carried(page.total),
      corrections = page.corrections.map(wireCorrection)
    )

  def wireCatalogueRef(r: Event.CatalogueRef): WireEvent.CatalogueRef =
    WireEvent.CatalogueRef(
      provider = WireEvent.Provider.lift.carried(r.provider),
      providerId = WireEvent.ProviderId.lift.carried(r.providerId),
      url = r.url.map(WireEvent.Url.lift.carried(_)),
      title = WireEvent.RefTitle.lift.carried(r.title),
      licence = WireEvent.Licence.lift.carried(r.licence),
      citation = WireEvent.Citation.lift.carried(r.citation),
      vei = r.vei.map(v => WireEvent.Vei.lift.carried(v)),
      magnitude = r.magnitude.map(m => WireEvent.Magnitude.lift.carried(m)),
      deaths = r.deaths.map(d => WireEvent.Deaths.lift.carried(d)),
      retrievedAt = r.retrievedAt.map(WireEvent.RetrievedAt.lift.carried(_))
    )

  def wireCatalogue(c: Event.CatalogueInfo): WireEvent.CatalogueInfo =
    WireEvent.CatalogueInfo(
      id = WireEvent.CatalogueId.lift.carried(c.id),
      title = WireEvent.CatalogueTitle.lift.carried(c.title),
      licence = WireEvent.Licence.lift.carried(c.licence),
      citation = WireEvent.Citation.lift.carried(c.citation),
      home = WireEvent.Home.lift.carried(c.home)
    )

  def wireAction(a: Event.Lead.Action): WireEvent.Lead.Action =
    WireEvent.Lead.Action(
      kind = WireEvent.ActionKind.lift.carried(a.kind),
      label = WireEvent.ActionLabel.lift.carried(a.label),
      command = WireEvent.Command.lift.carried(a.command),
      query = a.query.map(WireEvent.ActionQuery.lift.carried(_))
    )

  def wireLead(l: Event.Lead): WireEvent.Lead =
    WireEvent.Lead(
      eventId = WireEvent.Id.lift.carried(l.eventId),
      label = WireEvent.Label.lift.carried(l.label),
      kind = WireEvent.Kind.lift.carried(l.kind),
      tier = l.tier.transformInto[WireEvent.Tier],
      years = WireEvent.Years.lift.carried(l.years),
      text = WireEvent.LeadText.lift.carried(l.text),
      actions = l.actions.map(wireAction),
      findingsNear = WireEvent.FindingsNear.lift.carried(l.findingsNear),
      candidates = WireEvent.Candidates.lift.carried(l.candidates)
    )

  def wireLeadPage(page: Event.Lead.Page): WireEvent.Lead.Page =
    WireEvent.Lead.Page(
      total = WireEvent.Lead.Page.Total.lift.carried(page.total),
      leads = page.leads.map(wireLead)
    )

  def wireGeo(g: Event.Geo): WireEvent.Geo =
    WireEvent.Geo(
      id = WireEvent.Id.lift.carried(g.event.id),
      label = WireEvent.Label.lift.carried(g.event.label),
      kind = WireEvent.Kind.lift.carried(g.event.kind),
      scale = g.event.scale.transformInto[WireEvent.Scale],
      historicity = WireEvent.Historicity.lift.carried(g.event.historicity),
      timeSpan = wireTimeSpan(g.event.timeSpan),
      lat = WireEvent.Lat.lift.carried(g.lat),
      lon = WireEvent.Lon.lift.carried(g.lon),
      anchor = WireEvent.Anchor.lift.carried(g.anchor),
      placeId = g.event.placeId.map(WirePlace.Id.lift.carried(_)),
      placeLabel = g.placeLabel.map(WireEvent.PlaceLabel.lift.carried(_)),
      parentId = g.event.parentId.map(WireEvent.Id.lift.carried(_)),
      outline = g.outline.map(WireEvent.Outline.lift.carried(_)),
      tier = g.event.tier.transformInto[WireEvent.Tier],
      size = g.size.map(WireEvent.Size.lift.carried(_)),
      precision = g.event.precision.transformInto[WireEvent.Precision],
      dating = g.dating.map(WireEvent.GeoDating.lift.carried(_))
    )

  def wireGeoList(list: Event.Geo.List): WireEvent.Geo.List =
    WireEvent.Geo.List(
      events = list.events.map(wireGeo),
      unplaced = WireEvent.Geo.List.Unplaced.lift.carried(list.unplaced),
      imprecise = WireEvent.Geo.List.Imprecise.lift.carried(list.imprecise)
    )

  def wireEntry(entry: Event.Entry): WireEvent.Entry =
    val e = entry.event
    WireEvent.Entry(
      event = wireSummary(e),
      geometry = e.geometry.map(WireEvent.Geometry.lift.carried(_)),
      parent = entry.parent.map(wireSummary),
      children = entry.children.map(wireSummary),
      datings = entry.datings.map(wireDating),
      edges = entry.edges.map(wireEdge),
      participants = entry.participants.map(wireParticipant),
      wikidata = e.wikidata.map(WireEvent.Wikidata.lift.carried(_)),
      media = Vector.empty,
      tier = e.tier.transformInto[WireEvent.Tier],
      names = e.names.map(WireEvent.Names.lift.carried(_)),
      catalogue = entry.catalogueRefs.map(wireCatalogueRef),
      sources = entry.sources.map(wireSourceRef),
      findings = entry.findings.map(wireFindingRef),
      articles = Vector.empty,
      candidates = entry.candidates.map(wireCandidate),
      leads = entry.lead.toVector.map(wireLead),
      corrections = entry.corrections.map(wireCorrection),
      creator = e.creator.map(wireCreator),
      createdAt = e.createdAt.map(WireEvent.CreatedAt.lift.carried(_))
    )

  private def wireCreator(creator: Creator): Creation =
    creator match
      case Creator.Unattributed(surface) =>
        Creation(
          kind = Creation.Kind.Unattributed,
          surface = Some(wireSurface(surface)),
          plugin = None,
          workflow = None,
          agent = None,
          job = None
        )
      case Creator.Manual(surface) =>
        Creation(
          kind = Creation.Kind.Manual,
          surface = wireSurfacePart(surface),
          plugin = None,
          workflow = None,
          agent = None,
          job = None
        )
      case Creator.Automated(plugin, workflow, agent, surface) =>
        Creation(
          kind = Creation.Kind.Automated,
          surface = wireSurfacePart(surface),
          plugin = known(plugin).map(Creation.Plugin.lift.carried(_)),
          workflow = known(workflow).map(Creation.Workflow.lift.carried(_)),
          agent = wireAgentPart(agent),
          job = None
        )
      case Creator.Unknown(job) =>
        Creation(
          kind = Creation.Kind.Unknown,
          surface = None,
          plugin = None,
          workflow = None,
          agent = None,
          job = job.map(part => Creation.Job.lift.carried(part))
        )

  private def wireSurface(surface: Creator.Surface): Creation.Surface =
    surface match
      case Creator.Surface.Rest     => Creation.Surface.Rest
      case Creator.Surface.Mcp      => Creation.Surface.Mcp
      case Creator.Surface.Cli      => Creation.Surface.Cli
      case Creator.Surface.Web      => Creation.Surface.Web
      case Creator.Surface.Internal => Creation.Surface.Internal

  private def wireSurfacePart(part: Creator.Part[Creator.Surface]): Option[Creation.Surface] =
    part match
      case Creator.Part.Known(surface) => Some(wireSurface(surface))
      case Creator.Part.Unrecorded     => None

  private def known[A](part: Creator.Part[A]): Option[A] =
    part match
      case Creator.Part.Known(name) => Some(name)
      case Creator.Part.Unrecorded  => None

  private def wireAgentPart(part: Creator.Part[Creator.Agent]): Option[Creation.Agent] =
    part match
      case Creator.Part.Known(agent) =>
        agent match
          case Creator.Agent.Model(definition, provider, model) =>
            Some(
              Creation.Agent(
                Creation.Agent.Runner.Model,
                Some(Creation.Definition.lift.carried(definition)),
                Some(Creation.Provider.lift.carried(provider)),
                Some(Creation.Model.lift.carried(model))
              )
            )
          case Creator.Agent.RunModels(definition) =>
            Some(
              Creation.Agent(
                Creation.Agent.Runner.Model,
                definition.map(Creation.Definition.lift.carried(_)),
                None,
                None
              )
            )
          case Creator.Agent.Code => Some(Creation.Agent(Creation.Agent.Runner.Code, None, None, None))
      case Creator.Part.Unrecorded => None

  private def statusWire(status: Event.Correction.Status): WireEvent.StatusValue =
    status match
      case Event.Correction.Status.Active   => WireEvent.StatusValue("active")
      case Event.Correction.Status.Agreed   => WireEvent.StatusValue("agreed")
      case Event.Correction.Status.Conflict => WireEvent.StatusValue("conflict")
