package com.histmersion
package domain.catalogue.evidence

import domain.catalogue.events.Event
import domain.catalogue.evidence.passages.Passage
import domain.catalogue.places.CatalogueState
import domain.kernel.database.{ReadTx, WriteTx}
import domain.kernel.problem.{Outcome, Problem as KernelProblem, Problems}
import kernel.Newtype
import util.database.SharedState

import hearth.kindlings.optics.syntax.*
import io.github.iltotore.iron.constraint.any.Pure

import java.util.Locale
import java.util.regex.{Matcher, Pattern}

import scala.annotation.tailrec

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
  def anchor: Attestation.Anchor =
    if quote.exists(value => Attestation.Quote.rawOf(value).nonEmpty) || charStart.nonEmpty then
      Attestation.Anchor.Positional
    else Attestation.Anchor.Unpositioned

  def unanchored: Attestation =
    this.modify(_.charStart).setTo(None).modify(_.charEnd).setTo(None).modify(_.chunkOrd).setTo(None)

  def equivalent(other: Attestation): Attestation.Match =
    if targetType == other.targetType && targetId == other.targetId && quote == other.quote then Attestation.Match.Same
    else Attestation.Match.Different

  def reanchored(text: Passage.Text): Option[Attestation] =
    quote.flatMap(value => Attestation.Quote.reanchored(value, this, text))

  private[catalogue] def targets(targetType: Attestation.TargetType, targetId: Attestation.TargetId): Boolean =
    this.targetType == targetType && Attestation.TargetId.rawOf(this.targetId) == Attestation.TargetId.rawOf(targetId)

object Attestation:
  enum Anchor derives CanEqual:
    case Positional, Unpositioned

  enum Match derives CanEqual:
    case Same, Different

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

    private[evidence] def reanchored(quote: Quote, attestation: Attestation, text: Passage.Text): Option[Attestation] =
      located(quote, attestation.prefix, attestation.suffix, attestation.charStart, text).map(position =>
        attestation
          .modify(_.charStart)
          .setTo(Some(CharStart.lift.carried(position.start)))
          .modify(_.charEnd)
          .setTo(Some(CharEnd.lift.carried(position.end)))
          .modify(_.chunkOrd)
          .setTo(None)
      )

    def located(
        quote: Quote,
        prefix: Option[Prefix],
        suffix: Option[Suffix],
        hint: Option[CharStart],
        text: Passage.Text
    ): Option[Passage.Match] =
      val body = Passage.Text.rawOf(text)
      val needle = unwrap(quote)
      if needle.isEmpty then None
      else
        val exact = occurrences(body = body, needle = needle).map(start => (start, start + needle.length))
        val locations = if exact.nonEmpty then exact
        else
          val (normalized, positions) = collapsed(body)
          val wanted = collapsed(needle)._1.trim
          occurrences(body = normalized, needle = wanted).map(start =>
            (positions(start), positions(start + wanted.length - 1) + 1)
          )
        val beforeText = prefix.fold("")(Prefix.rawOf)
        val afterText = suffix.fold("")(Suffix.rawOf)
        locations
          .minByOption { (start, end) =>
            val before =
              body.take(start).reverseIterator.zip(beforeText.reverseIterator).takeWhile((a, b) => a == b).length
            val after = body.drop(end).iterator.zip(afterText.iterator).takeWhile((a, b) => a == b).length
            val distance = hint.fold(0L)(hint => (start.toLong - CharStart.rawOf(hint).toLong).abs)
            (-before - after, distance, start)
          }
          .map { (start, end) =>
            Passage.Match(Passage.Match.Start.at(start), Passage.Match.End.at(end))
          }

    private def occurrences(body: String, needle: String): Vector[Int] =
      if needle.isEmpty then Vector.empty
      else Iterator.iterate(body.indexOf(needle))(start => body.indexOf(needle, start + 1)).takeWhile(_ >= 0).toVector

    private def collapsed(text: String): (String, Vector[Int]) =
      val result = StringBuilder()
      val positions = Vector.newBuilder[Int]
      var previous = false
      text.indices.foreach { index =>
        val current = text.charAt(index)
        val whitespace = current.isWhitespace
        if !whitespace || !previous then
          val _ = result.append(if whitespace then ' ' else current)
          positions += index
        previous = whitespace
      }
      (result.toString, positions.result())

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

  trait SourceReferences:
    def renamed(from: Event.Citekey, to: Event.Citekey)(using WriteTx): Either[Problems, SourceReferences.Renamed]
    def counted(citekey: Event.Citekey)(using ReadTx): Either[Problems, SourceReferences.Counted]
    def deleting(citekey: Event.Citekey)(using WriteTx): Either[Problems, Unit]

  object SourceReferences:
    type Rows = Rows.T
    object Rows extends Newtype[Int, Pure]:
      private[catalogue] def counted(raw: Int): Rows = carry(raw)

    final case class Renamed(findings: Rows, embedded: Rows)

    final case class Counted(own: Rows, pointing: Rows)

    final case class Retarget(id: Id, targetType: TargetType, to: TargetId)

    private def replaceToken(text: String, from: String, to: String): String =
      s"(?<![a-z0-9_.-])${Pattern.quote(from)}(?![a-z0-9_.-])".r.replaceAllIn(text, Matcher.quoteReplacement(to))

    private[catalogue] def renamedTarget(
        targetType: TargetType,
        target: TargetId,
        from: Event.Citekey,
        to: Event.Citekey
    ): Option[TargetId] =
      val raw = TargetId.rawOf(target)
      val prefix = Event.Citekey.rawOf(from) + "#"
      targetType match
        case TargetType.Finding =>
          Option.when(raw.startsWith(prefix))(TargetId.lifted(Event.Citekey.rawOf(to) + "#" + raw.drop(prefix.length)))
        case TargetType.Edge | TargetType.EventDating =>
          val next = replaceToken(text = raw, from = Event.Citekey.rawOf(from), to = Event.Citekey.rawOf(to))
          Option.when(next != raw)(TargetId.lifted(next))
        case TargetType.Event | TargetType.Place => None

    private[catalogue] def goesWith(targetType: TargetType, target: TargetId, citekey: Event.Citekey): Boolean =
      val raw = TargetId.rawOf(target)
      val key = Event.Citekey.rawOf(citekey)
      targetType match
        case TargetType.Finding                  => raw.startsWith(key + "#")
        case TargetType.Edge                     => raw.split('|').headOption.contains(key)
        case TargetType.EventDating              => replaceToken(text = raw, from = key, to = "\u0000") != raw
        case TargetType.Event | TargetType.Place => false

    private[catalogue] def retargets(
        found: Vector[Attestation],
        from: Event.Citekey,
        to: Event.Citekey
    ): Vector[Retarget] =
      found
        .flatMap(attestation =>
          renamedTarget(attestation.targetType, attestation.targetId, from = from, to = to)
            .map(next => Retarget(attestation.id, attestation.targetType, next))
        )
        .sortBy(retarget => Id.rawOf(retarget.id))

    private[catalogue] def renamedOf(retargets: Vector[Retarget]): Renamed =
      val findings = retargets.count(_.targetType == TargetType.Finding)
      Renamed(findings = Rows.counted(findings), embedded = Rows.counted(retargets.size - findings))

    private[catalogue] def pointing(attestation: Attestation, citekey: Event.Citekey): Boolean =
      attestation.citekey != citekey && goesWith(attestation.targetType, attestation.targetId, citekey)

    trait Kept:
      def restore(): Unit

    final class InMemory(state: SharedState[CatalogueState]) extends SourceReferences:
      def kept: Kept =
        val before = state.get()
        () => state.set(before)

      def renamed(from: Event.Citekey, to: Event.Citekey)(using WriteTx): Either[Problems, Renamed] =
        state.joined {
          @tailrec def attempt(): Renamed =
            val before: CatalogueState = state.get()
            val moves = retargets(before.attestations, from = from, to = to)
            val targets = moves.map(move => move.id -> move.to).toMap
            val after = before
              .modify(_.attestations)
              .using(_.map { attestation =>
                val moved =
                  targets.get(attestation.id).fold(attestation)(next => attestation.modify(_.targetId).setTo(next))
                if moved.citekey == from then moved.modify(_.citekey).setTo(to) else moved
              })
            if CatalogueState.compareAndSet(state)(before = before, after = after) then renamedOf(moves) else attempt()
          Right(attempt())
        }

      def counted(citekey: Event.Citekey)(using ReadTx): Either[Problems, Counted] = {
        val all = state.get().attestations
        Right(
          Counted(
            own = Rows.counted(all.count(_.citekey == citekey)),
            pointing = Rows.counted(all.count(pointing(_, citekey)))
          )
        )
      }

      def deleting(citekey: Event.Citekey)(using WriteTx): Either[Problems, Unit] =
        state.joined {
          val _ = CatalogueState.updated(state)((kept: CatalogueState) =>
            kept
              .modify(_.attestations)
              .using(_.filterNot(found => found.citekey == citekey || pointing(found, citekey)))
          )
          Right(())
        }

  enum Problem extends KernelProblem derives CanEqual:
    case Missing(id: Id)
    case UnknownTarget(raw: Event.Malformed, known: Vector[Event.Malformed])
    case MissingSource(citekey: Event.Citekey)

    def outcome: Outcome = this match
      case Missing(_)          => Outcome.NotFound
      case UnknownTarget(_, _) => Outcome.Usage
      case MissingSource(_)    => Outcome.NotFound
