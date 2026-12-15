package com.histmersion
package api.catalogue.evidence

import api.catalogue.events.Event
import api.kernel.Markdown
import kernel.Newtype
import kernel.boundary.json.NewtypeJson.given
import kernel.boundary.json.WireConfig.given
import kernel.boundary.text.Show.shown

import hearth.kindlings.jsoniterderivation.KindlingsJsonValueCodec
import hearth.kindlings.tapirschemaderivation.KindlingsSchema
import io.github.iltotore.iron.constraint.any.Pure

final case class Attestation(
    id: Attestation.Id,
    citekey: Event.Citekey,
    targetType: Attestation.TargetType,
    targetId: Attestation.TargetId,
    quote: Option[Attestation.Quote],
    prefix: Option[Attestation.Prefix],
    suffix: Option[Attestation.Suffix],
    charStart: Option[Attestation.CharStart],
    charEnd: Option[Attestation.CharEnd],
    chunkOrd: Option[Attestation.ChunkOrd],
    page: Option[Attestation.PageLabel],
    canvas: Option[Attestation.Canvas],
    xywh: Option[Attestation.Xywh],
    ctsUrn: Option[Attestation.CtsUrn],
    note: Option[Attestation.Note]
) derives KindlingsJsonValueCodec,
      KindlingsSchema:
  private[evidence] def markdownLine: String =
    val locators = Vector(
      page.map(p => s"p.${p.shown}"),
      chunkOrd.map(o => s"chunk ${o.shown}"),
      charStart.flatMap(s => charEnd.map(e => s"chars ${s.shown}–${e.shown}")),
      ctsUrn.map(u => s"CTS `${u.shown}`"),
      canvas.map(c => xywh.fold(s"canvas ${c.shown}")(r => s"canvas ${c.shown}#xywh=${r.shown}"))
    ).flatten
    val locatorText = if locators.isEmpty then "" else s" (${locators.mkString("; ")})"
    val quoted = quote.fold("")(t => s""" "${Attestation.clip(t.shown)}"""")
    val noted = note.fold("")(n => s" — ${n.shown}")
    s"- `#${id.shown}` [[${citekey.shown}]] → ${targetType.shown}:`${targetId.shown}`$locatorText$quoted$noted"

  def markdown: Markdown =
    val header = s"# Attestation #${id.shown}\n\n_[[${citekey.shown}]] → ${targetType.shown}:`${targetId.shown}`_"
    val locators = Vector(
      page.map(p => s"**Page:** ${p.shown}"),
      chunkOrd.map(o => s"**Chunk:** ${o.shown}"),
      charStart.flatMap(s => charEnd.map(e => s"**Chars:** ${s.shown}–${e.shown}")),
      ctsUrn.map(u => s"**CTS URN:** `${u.shown}`"),
      canvas.map(c => s"**Canvas:** ${c.shown}"),
      xywh.map(r => s"**Region:** ${r.shown}")
    ).flatten
    val locatorBlock = if locators.isEmpty then "" else "\n\n" + locators.mkString("  \n")
    val quoted =
      quote.fold("")(t =>
        val context = Vector(
          prefix.map(p => s"…${p.shown}"),
          Some(s"**${t.shown}**"),
          suffix.map(s => s"${s.shown}…")
        ).flatten.mkString
        s"\n\n> $context"
      )
    val noted = note.fold("")(n => s"\n\n${n.shown}")
    Markdown.lines(Vector(header + locatorBlock + quoted + noted))

object Attestation:
  type Id = Id.T
  object Id extends Newtype[Long, Pure]

  type TargetType = TargetType.T
  object TargetType extends Newtype[String, Pure]

  type TargetId = TargetId.T
  object TargetId extends Newtype[String, Pure]

  type Quote = Quote.T
  object Quote extends Newtype[String, Pure]

  type Prefix = Prefix.T
  object Prefix extends Newtype[String, Pure]

  type Suffix = Suffix.T
  object Suffix extends Newtype[String, Pure]

  type CharStart = CharStart.T
  object CharStart extends Newtype[Int, Pure]

  type CharEnd = CharEnd.T
  object CharEnd extends Newtype[Int, Pure]

  type ChunkOrd = ChunkOrd.T
  object ChunkOrd extends Newtype[Int, Pure]

  type PageLabel = PageLabel.T
  object PageLabel extends Newtype[String, Pure]

  type Canvas = Canvas.T
  object Canvas extends Newtype[String, Pure]

  type Xywh = Xywh.T
  object Xywh extends Newtype[String, Pure]

  type CtsUrn = CtsUrn.T
  object CtsUrn extends Newtype[String, Pure]

  type Note = Note.T
  object Note extends Newtype[String, Pure]

  private def clip(text: String): String = if text.length > 80 then text.take(77) + "…" else text

  final case class Page(
      total: Page.Total,
      attestations: Vector[Attestation],
      offset: Page.Offset,
      next: Option[Page.Offset]
  ) derives KindlingsJsonValueCodec,
        KindlingsSchema:
    def markdownList: Markdown =
      val offset = Page.Offset.rawOf(this.offset)
      val total = Page.Total.rawOf(this.total)
      if attestations.isEmpty then
        val past = if offset == 0 then "" else s"\n\n_offset=$offset is past the end: there are ${total}_"
        Markdown.lines(Vector(s"_No matching attestations._$past"))
      else
        val all = offset == 0 && attestations.size >= total
        val header =
          if all then s"### ${attestations.size} attestation(s)"
          else s"### ${attestations.size} of $total attestation(s)"
        val footer =
          if all then Vector.empty
          else
            val nextText = next.fold("")(value => s" — next: offset=${Page.Offset.rawOf(value)}")
            Vector("", s"_showing ${offset.toLong + 1}–${offset.toLong + attestations.size} of $total$nextText" + "_")
        Markdown.lines(Vector(header, "") ++ attestations.map(_.markdownLine) ++ footer)

  object Page:
    type Total = Total.T
    object Total extends Newtype[Int, Pure]:
      private[evidence] def rawOf(value: Total): Int = unwrap(value)

    type Offset = Offset.T
    object Offset extends Newtype[Int, Pure]:
      private[evidence] def rawOf(value: Offset): Int = unwrap(value)

  final case class Add(
      citekey: Event.Citekey,
      targetType: TargetType,
      targetId: TargetId,
      quote: Option[Quote],
      prefix: Option[Prefix],
      suffix: Option[Suffix],
      charStart: Option[CharStart],
      charEnd: Option[CharEnd],
      chunkOrd: Option[ChunkOrd],
      page: Option[PageLabel],
      canvas: Option[Canvas],
      xywh: Option[Xywh],
      ctsUrn: Option[CtsUrn],
      note: Option[Note]
  ) derives KindlingsJsonValueCodec,
        KindlingsSchema
