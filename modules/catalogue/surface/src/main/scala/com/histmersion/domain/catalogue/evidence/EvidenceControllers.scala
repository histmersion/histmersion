package com.histmersion
package domain.catalogue.evidence

import api.catalogue.events.{Event as WireEvent, EventsOperations}
import api.catalogue.evidence.{
  Attestation as WireAttestation,
  EventLinks as WireEventLinks,
  EvidenceOperations,
  PatchBody
}
import api.kernel.time.Year as WireYear
import domain.catalogue.events.{Event, EventsControllers}
import domain.catalogue.gazetteer.RawText
import domain.kernel.creator.Creator
import domain.kernel.grant.Granted
import domain.kernel.principal.Principal
import domain.kernel.problem.Problems
import util.nonempty.NonEmptyVector
import util.runtime.Live

final class EvidenceControllers(
    attestations: AttestationService,
    links: EventLinkService,
    events: Live[EventsControllers],
    limits: EventsControllers.Limits
):
  def list(input: EvidenceOperations.ListInput)(using
      granted: Granted.CatalogueRead
  ): Either[Problems, WireAttestation.Page] =
    for
      targetType <- targetTypeOf(input._2.map(t => WireAttestation.TargetType.lift.carried(t)))
      found <- attestations.list(
        citekey = input._1.map(ck => Event.Citekey.lift.carried(ck)),
        targetType = targetType,
        targetId = input._3.map(ti => Attestation.TargetId.lift.carried(ti)),
        limit = page(input._4),
        offset =
          input._5.map(o => AttestationService.Offset.lift.carried(o)).getOrElse(AttestationService.Offset.counted(0))
      )
    yield wirePage(found)

  def show(id: WireAttestation.Id)(using granted: Granted.CatalogueRead): Either[Problems, WireAttestation] =
    attestations.get(Attestation.Id.lift.carried(id)).map(wireOf)

  def put(body: WireAttestation.Add)(using granted: Granted.CatalogueWrite): Either[Problems, WireAttestation] =
    for
      targetType <- targetTypeOf(body.targetType)
      created <- attestations.add(addOf(body, targetType))(using creator(granted.principal))(using granted)
    yield wireOf(created)

  def patch(input: (WireAttestation.Id, PatchBody))(using
      granted: Granted.CatalogueWrite
  ): Either[Problems, WireAttestation] =
    val (id, body) = input
    attestations
      .patch(Attestation.Id.lift.carried(id), patchOf(body))(using creator(granted.principal))(using granted)
      .map(wireOf)

  def remove(id: WireAttestation.Id)(using granted: Granted.CatalogueWrite): Either[Problems, WireAttestation] =
    attestations.remove(Attestation.Id.lift.carried(id)).map(wireOf)

  def linksQuery(input: EvidenceOperations.LinksInput)(using
      read: Granted.CatalogueRead,
      write: Granted.CatalogueWrite
  ): Either[Problems, WireEventLinks.Answer] =
    input._1 match
      case Some(id) =>
        links
          .links(Event.Id.lift.carried(id))(using creator(write.principal))(using read, write)
          .map(found => WireEventLinks.Answer(links = Some(wireLinks(found)), leads = None))
      case None => leadsQuery(input)

  def leadsQuery(input: EvidenceOperations.LinksInput)(using
      read: Granted.CatalogueRead
  ): Either[Problems, WireEventLinks.Answer] =
    val mapped: EventsOperations.ListInput = (
      None,
      Vector.empty,
      Vector.empty,
      input._2.map(y => WireYear.lift.carried(y)),
      input._3.map(y => WireYear.lift.carried(y)),
      input._4.map(l => EventsOperations.Limit.lift.carried(l)),
      input._5.map(o => EventsOperations.Offset.lift.carried(o)),
      None,
      None,
      None,
      None,
      None,
      None,
      None,
      None
    )
    events.current.leads(mapped).map(page => WireEventLinks.Answer(links = None, leads = Some(page)))

  def storedLinksQuery(input: EvidenceOperations.LinksInput)(using
      read: Granted.CatalogueRead
  ): Either[Problems, Option[WireEventLinks.Answer]] =
    input._1 match
      case Some(id) =>
        links
          .storedLinks(Event.Id.lift.carried(id))
          .map(_.map(found => WireEventLinks.Answer(links = Some(wireLinks(found)), leads = None)))
      case None => leadsQuery(input).map(answer => Some(answer))

  def linksFor(id: EvidenceOperations.EventId)(using
      read: Granted.CatalogueRead,
      write: Granted.CatalogueWrite
  ): Either[Problems, WireEventLinks] =
    links
      .links(Event.Id.lift.carried(id))(using creator(write.principal))(using read, write)
      .map(wireLinks)

  def storedLinksFor(id: EvidenceOperations.EventId)(using
      read: Granted.CatalogueRead
  ): Either[Problems, Option[WireEventLinks]] =
    links.storedLinks(Event.Id.lift.carried(id)).map(_.map(wireLinks))

  def applyLinks(input: (EvidenceOperations.EventId, WireEventLinks.ApplyRequest))(using
      read: Granted.CatalogueRead,
      write: Granted.CatalogueWrite
  ): Either[Problems, WireEventLinks.ApplyResult] =
    val (id, body) = input
    val request = EventLinkService.Apply(
      recompute =
        if body.recompute.contains(WireEventLinks.Recompute(literal = true)) then EventLinkService.Recompute.Recompute
        else EventLinkService.Recompute.Reuse,
      confirm = body.confirm.getOrElse(Vector.empty).map(ck => Event.Citekey.lift.carried(ck)),
      reject = body.reject.getOrElse(Vector.empty).map(ck => Event.Citekey.lift.carried(ck))
    )
    links
      .apply(Event.Id.lift.carried(id), request)(using creator(write.principal))(using read, write)
      .map(result =>
        WireEventLinks.ApplyResult(
          links = wireLinks(result.links),
          attested = result.attested.map(wireOf),
          refused = result.refused.map(refusalOf),
          rejected = result.rejected.map(ck => WireEvent.Citekey.lift.carried(ck))
        )
      )

  private def targetTypeOf(
      raw: Option[WireAttestation.TargetType]
  ): Either[Problems, Option[Attestation.TargetType]] =
    raw match
      case None        => Right(None)
      case Some(value) => targetTypeOf(value).map(Some(_))

  private def targetTypeOf(raw: WireAttestation.TargetType): Either[Problems, Attestation.TargetType] =
    Attestation.TargetType.parse(Attestation.TargetType.Raw.lift.carried(raw)) match
      case Some(found) => Right(found)
      case None        =>
        Left(
          NonEmptyVector.one(
            Attestation.Problem.UnknownTarget(
              Event.Malformed.lift.carried(raw),
              Attestation.TargetType.known.map(r => Event.Malformed.lifted(Attestation.TargetType.Raw.rawOf(r)))
            )
          )
        )

  private def addOf(body: WireAttestation.Add, targetType: Attestation.TargetType): Attestation.Add =
    Attestation.Add(
      citekey = Event.Citekey.lift.carried(body.citekey),
      targetType = targetType,
      targetId = Attestation.TargetId.lift.carried(body.targetId),
      quote = body.quote.map(v => Attestation.Quote.lift.carried(v)),
      prefix = body.prefix.map(v => Attestation.Prefix.lift.carried(v)),
      suffix = body.suffix.map(v => Attestation.Suffix.lift.carried(v)),
      charStart = body.charStart.map(v => Attestation.CharStart.lift.carried(v)),
      charEnd = body.charEnd.map(v => Attestation.CharEnd.lift.carried(v)),
      chunkOrd = body.chunkOrd.map(v => Attestation.ChunkOrd.lift.carried(v)),
      page = body.page.map(v => Attestation.PageLabel.lift.carried(v)),
      canvas = body.canvas.map(v => Attestation.Canvas.lift.carried(v)),
      xywh = body.xywh.map(v => Attestation.Xywh.lift.carried(v)),
      ctsUrn = body.ctsUrn.map(v => Attestation.CtsUrn.lift.carried(v)),
      note = body.note.map(v => Attestation.Note.lift.carried(v))
    )

  private def patchOf(body: PatchBody): Attestation.Patch =
    Attestation.Patch(
      quote = body.quote.map(v => Attestation.Quote.lift.carried(v)),
      prefix = body.prefix.map(v => Attestation.Prefix.lift.carried(v)),
      suffix = body.suffix.map(v => Attestation.Suffix.lift.carried(v)),
      charStart = body.charStart.map(v => Attestation.CharStart.lift.carried(v)),
      charEnd = body.charEnd.map(v => Attestation.CharEnd.lift.carried(v)),
      chunkOrd = body.chunkOrd.map(v => Attestation.ChunkOrd.lift.carried(v)),
      page = body.page.map(v => Attestation.PageLabel.lift.carried(v)),
      canvas = body.canvas.map(v => Attestation.Canvas.lift.carried(v)),
      xywh = body.xywh.map(v => Attestation.Xywh.lift.carried(v)),
      ctsUrn = body.ctsUrn.map(v => Attestation.CtsUrn.lift.carried(v)),
      note = body.note.map(v => Attestation.Note.lift.carried(v))
    )

  private def wireOf(a: Attestation): WireAttestation =
    WireAttestation(
      id = WireAttestation.Id.lift.carried(a.id),
      citekey = WireEvent.Citekey.lift.carried(a.citekey),
      targetType = WireAttestation.TargetType.lift.carried(
        Attestation.TargetType.Raw.lifted(Attestation.TargetType.wireOf(a.targetType))
      ),
      targetId = WireAttestation.TargetId.lift.carried(a.targetId),
      quote = a.quote.map(v => WireAttestation.Quote.lift.carried(v)),
      prefix = a.prefix.map(v => WireAttestation.Prefix.lift.carried(v)),
      suffix = a.suffix.map(v => WireAttestation.Suffix.lift.carried(v)),
      charStart = a.charStart.map(v => WireAttestation.CharStart.lift.carried(v)),
      charEnd = a.charEnd.map(v => WireAttestation.CharEnd.lift.carried(v)),
      chunkOrd = a.chunkOrd.map(v => WireAttestation.ChunkOrd.lift.carried(v)),
      page = a.page.map(v => WireAttestation.PageLabel.lift.carried(v)),
      canvas = a.canvas.map(v => WireAttestation.Canvas.lift.carried(v)),
      xywh = a.xywh.map(v => WireAttestation.Xywh.lift.carried(v)),
      ctsUrn = a.ctsUrn.map(v => WireAttestation.CtsUrn.lift.carried(v)),
      note = a.note.map(v => WireAttestation.Note.lift.carried(v))
    )

  private def wirePage(page: Attestation.Page): WireAttestation.Page =
    WireAttestation.Page(
      total = WireAttestation.Page.Total.lift.carried(page.total),
      attestations = page.attestations.map(wireOf),
      offset = WireAttestation.Page.Offset.lift.carried(page.offset),
      next = page.next.map(WireAttestation.Page.Offset.lift.carried(_))
    )

  private def refusalOf(refusal: EventLinkService.Refusal): WireEventLinks.Refused =
    val text = refusal match
      case EventLinkService.Refusal.NoSuchSource(citekey)     => s"${Event.Citekey.rawOf(citekey)}: no such source"
      case EventLinkService.Refusal.AlreadyAttests(citekey)   => s"${Event.Citekey.rawOf(citekey)}: already attests it"
      case EventLinkService.Refusal.NoPassage(citekey, names) =>
        s"${Event.Citekey.rawOf(citekey)}: no passage of its text names the event " +
          s"(${names.map(Event.Candidate.Passage.Name.rawOf).mkString(", ")}) — not attested"
    WireEventLinks.Refused.lift.carried(RawText.lifted(text))

  private def wireLinks(found: EventLinkService.Links): WireEventLinks =
    WireEventLinks(
      eventId = WireEvent.Id.lift.carried(found.eventId),
      label = WireEvent.Label.lift.carried(found.label),
      candidates = found.candidates.map(EventsControllers.wireCandidate)
    )

  private def page(asked: Option[EvidenceOperations.Limit]): AttestationService.Limit =
    val size = AttestationService.Limit.lift.carried(limits.pageSize)
    val cap = AttestationService.Limit.lift.carried(limits.maxPage)
    val wanted = asked
      .map(l => AttestationService.Limit.lift.carried(l))
      .filter(l => AttestationService.Limit.rawOf(l) > 0)
      .getOrElse(size)
    AttestationService.Limit.lifted(
      AttestationService.Limit.rawOf(wanted).max(1).min(AttestationService.Limit.rawOf(cap).max(1))
    )

  private def creator(principal: Principal): Creator = principal match
    case Principal.Anonymous => Creator.Unattributed(Creator.Surface.Internal)
    case Principal.Person(_) => Creator.Manual(Creator.Part.Unrecorded)
    case Principal.Local     => Creator.Unattributed(Creator.Surface.Rest)
