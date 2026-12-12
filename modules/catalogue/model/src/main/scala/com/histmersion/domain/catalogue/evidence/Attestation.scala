package com.histmersion
package domain.catalogue.evidence

import domain.catalogue.events.Event
import domain.kernel.problem.{Outcome, Problem as KernelProblem}
import kernel.Newtype

import io.github.iltotore.iron.constraint.any.Pure

import java.util.Locale

final case class Attestation(
    id: Attestation.Id,
    citekey: Event.Citekey,
    targetType: Attestation.TargetType,
    targetId: Attestation.TargetId,
    quote: Option[Attestation.Quote] = None,
    prefix: Option[Attestation.Prefix] = None,
    suffix: Option[Attestation.Suffix] = None,
    charStart: Option[Attestation.CharStart] = None,
    charEnd: Option[Attestation.CharEnd] = None,
    chunkOrd: Option[Attestation.ChunkOrd] = None,
    page: Option[Attestation.PageLabel] = None,
    canvas: Option[Attestation.Canvas] = None,
    xywh: Option[Attestation.Xywh] = None,
    ctsUrn: Option[Attestation.CtsUrn] = None,
    note: Option[Attestation.Note] = None
):
  private[catalogue] def targets(targetType: Attestation.TargetType, targetId: Attestation.TargetId): Boolean =
    this.targetType == targetType && Attestation.TargetId.rawOf(this.targetId) == Attestation.TargetId.rawOf(targetId)

object Attestation:
  type Id = Id.T
  object Id extends Newtype[Long, Pure]:
    private[catalogue] def lifted(raw: Long): Id = carry(raw)
    private[catalogue] def rawOf(value: Id): Long = unwrap(value)

  type TargetId = TargetId.T
  object TargetId extends Newtype[String, Pure]:
    private[catalogue] def lifted(raw: String): TargetId = carry(raw)
    private[catalogue] def rawOf(value: TargetId): String = unwrap(value)

  type Quote = Quote.T
  object Quote extends Newtype[String, Pure]:
    private[catalogue] def lifted(raw: String): Quote = carry(raw)
    private[catalogue] def rawOf(value: Quote): String = unwrap(value)

  type Prefix = Prefix.T
  object Prefix extends Newtype[String, Pure]:
    private[catalogue] def lifted(raw: String): Prefix = carry(raw)
    private[catalogue] def rawOf(value: Prefix): String = unwrap(value)

  type Suffix = Suffix.T
  object Suffix extends Newtype[String, Pure]:
    private[catalogue] def lifted(raw: String): Suffix = carry(raw)
    private[catalogue] def rawOf(value: Suffix): String = unwrap(value)

  type CharStart = CharStart.T
  object CharStart extends Newtype[Int, Pure]:
    private[catalogue] def lifted(raw: Int): CharStart = carry(raw)
    private[catalogue] def rawOf(value: CharStart): Int = unwrap(value)

  type CharEnd = CharEnd.T
  object CharEnd extends Newtype[Int, Pure]:
    private[catalogue] def lifted(raw: Int): CharEnd = carry(raw)
    private[catalogue] def rawOf(value: CharEnd): Int = unwrap(value)

  type ChunkOrd = ChunkOrd.T
  object ChunkOrd extends Newtype[Int, Pure]:
    private[catalogue] def lifted(raw: Int): ChunkOrd = carry(raw)
    private[catalogue] def rawOf(value: ChunkOrd): Int = unwrap(value)

  type PageLabel = PageLabel.T
  object PageLabel extends Newtype[String, Pure]:
    private[catalogue] def lifted(raw: String): PageLabel = carry(raw)
    private[catalogue] def rawOf(value: PageLabel): String = unwrap(value)

  type Canvas = Canvas.T
  object Canvas extends Newtype[String, Pure]:
    private[catalogue] def lifted(raw: String): Canvas = carry(raw)
    private[catalogue] def rawOf(value: Canvas): String = unwrap(value)

  type Xywh = Xywh.T
  object Xywh extends Newtype[String, Pure]:
    private[catalogue] def lifted(raw: String): Xywh = carry(raw)
    private[catalogue] def rawOf(value: Xywh): String = unwrap(value)

  type CtsUrn = CtsUrn.T
  object CtsUrn extends Newtype[String, Pure]:
    private[catalogue] def lifted(raw: String): CtsUrn = carry(raw)
    private[catalogue] def rawOf(value: CtsUrn): String = unwrap(value)

  type Note = Note.T
  object Note extends Newtype[String, Pure]:
    private[catalogue] def lifted(raw: String): Note = carry(raw)
    private[catalogue] def rawOf(value: Note): String = unwrap(value)

  enum TargetType(val wire: TargetType.Raw) derives CanEqual:
    case Finding extends TargetType(TargetType.Raw.lifted("finding"))
    case Event extends TargetType(TargetType.Raw.lifted("event"))
    case EventDating extends TargetType(TargetType.Raw.lifted("event_dating"))
    case Place extends TargetType(TargetType.Raw.lifted("place"))
    case Edge extends TargetType(TargetType.Raw.lifted("edge"))

  object TargetType:
    type Raw = Raw.T
    object Raw extends Newtype[String, Pure]:
      private[catalogue] def lifted(raw: String): Raw = carry(raw)
      private[catalogue] def rawOf(value: Raw): String = unwrap(value)

    def parse(raw: Raw): Option[TargetType] =
      Raw.rawOf(raw).trim.toLowerCase(Locale.ROOT) match
        case "finding"      => Some(Finding)
        case "event"        => Some(Event)
        case "event_dating" => Some(EventDating)
        case "place"        => Some(Place)
        case "edge"         => Some(Edge)
        case _              => None

    def known: Vector[Raw] =
      Vector(Finding, Event, EventDating, Place, Edge).map(wireOf).map(Raw.lifted)

    private[catalogue] def wireOf(targetType: TargetType): String = targetType match
      case Finding     => "finding"
      case Event       => "event"
      case EventDating => "event_dating"
      case Place       => "place"
      case Edge        => "edge"

  final case class Page(
      total: Page.Total,
      attestations: Vector[Attestation],
      offset: Page.Offset,
      next: Option[Page.Offset]
  )

  object Page:
    type Total = Total.T
    object Total extends Newtype[Int, Pure]:
      private[catalogue] def counted(raw: Int): Total = carry(raw)
      private[catalogue] def rawOf(value: Total): Int = unwrap(value)

    type Offset = Offset.T
    object Offset extends Newtype[Int, Pure]:
      private[catalogue] def counted(raw: Int): Offset = carry(raw)
      private[catalogue] def rawOf(value: Offset): Int = unwrap(value)

  final case class Add(
      citekey: Event.Citekey,
      targetType: TargetType,
      targetId: TargetId,
      quote: Option[Quote] = None,
      prefix: Option[Prefix] = None,
      suffix: Option[Suffix] = None,
      charStart: Option[CharStart] = None,
      charEnd: Option[CharEnd] = None,
      chunkOrd: Option[ChunkOrd] = None,
      page: Option[PageLabel] = None,
      canvas: Option[Canvas] = None,
      xywh: Option[Xywh] = None,
      ctsUrn: Option[CtsUrn] = None,
      note: Option[Note] = None
  )

  final case class Patch(
      quote: Option[Quote] = None,
      prefix: Option[Prefix] = None,
      suffix: Option[Suffix] = None,
      charStart: Option[CharStart] = None,
      charEnd: Option[CharEnd] = None,
      chunkOrd: Option[ChunkOrd] = None,
      page: Option[PageLabel] = None,
      canvas: Option[Canvas] = None,
      xywh: Option[Xywh] = None,
      ctsUrn: Option[CtsUrn] = None,
      note: Option[Note] = None
  )

  enum Problem extends KernelProblem derives CanEqual:
    case Missing(id: Id)
    case UnknownTarget(raw: Event.Malformed, known: Vector[Event.Malformed])
    case MissingSource(citekey: Event.Citekey)

    def outcome: Outcome = this match
      case Missing(_)          => Outcome.NotFound
      case UnknownTarget(_, _) => Outcome.Usage
      case MissingSource(_)    => Outcome.NotFound
