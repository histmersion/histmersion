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

final case class EventLinks(
    eventId: Event.Id,
    label: Event.Label,
    candidates: Vector[Event.Candidate]
) derives KindlingsJsonValueCodec,
      KindlingsSchema:
  def markdown: Markdown =
    if candidates.isEmpty then
      Markdown.lines(Vector(s"_No source in the corpus is near `${eventId.shown}` in time and space or names it._"))
    else
      Markdown.lines(
        Vector(
          s"## Sources that may discuss ${label.shown} (`${eventId.shown}`)",
          "",
          "_Proposed from findings near it and passages naming it — unconfirmed until confirmed (an attestation)._",
          ""
        ) ++ candidates.map(EventLinks.line)
      )

object EventLinks:
  final case class Answer(
      links: Option[EventLinks],
      leads: Option[Event.Lead.Page]
  ) derives KindlingsJsonValueCodec,
        KindlingsSchema

  type Recompute = Recompute.T
  object Recompute extends Newtype[Boolean, Pure]:
    private[evidence] def rawOf(value: Recompute): Boolean = unwrap(value)
  final case class ApplyRequest(
      recompute: Option[Recompute],
      confirm: Option[Vector[Event.Citekey]],
      reject: Option[Vector[Event.Citekey]]
  ) derives KindlingsJsonValueCodec,
        KindlingsSchema

  type Refused = Refused.T
  object Refused extends Newtype[String, Pure]

  final case class ApplyResult(
      links: EventLinks,
      attested: Vector[Attestation],
      refused: Vector[Refused],
      rejected: Vector[Event.Citekey]
  ) derives KindlingsJsonValueCodec,
        KindlingsSchema

  object ApplyResult:
    extension (result: ApplyResult)
      def markdown: Markdown =
        val attested =
          if result.attested.isEmpty then Vector.empty
          else Vector("", "attested:") ++ result.attested.map(a => s"- [[${a.citekey.shown}]] #${a.id.shown}")
        val refused =
          if result.refused.isEmpty then Vector.empty
          else Vector("", "refused:") ++ result.refused.map(r => s"- ${r.shown}")
        val rejected =
          if result.rejected.isEmpty then Vector.empty
          else Vector("", "rejected:") ++ result.rejected.map(ck => s"- [[${ck.shown}]]")
        val extra = attested ++ refused ++ rejected
        if extra.isEmpty then result.links.markdown
        else Markdown.lines(result.links.markdown.shown.linesIterator.toVector ++ extra)

  private[evidence] def line(candidate: Event.Candidate): String =
    s"- [[${candidate.citekey.shown}]]${candidate.title.fold("")(t => s" — ${t.shown}")} · score ${candidate.score.shown} · ${candidate.status.shown}" +
      (if candidate.reasons.isEmpty then "" else s" — ${candidate.reasons.map(_.shown).mkString("; ")}")
