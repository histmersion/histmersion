package com.histmersion
package api.catalogue.evidence

import api.catalogue.events.Event
import api.kernel.Markdown
import api.kernel.WireConfig.given
import kernel.boundary.json.NewtypeJson.given
import kernel.boundary.text.Show.shown

import hearth.kindlings.jsoniterderivation.KindlingsJsonValueCodec
import hearth.kindlings.tapirschemaderivation.KindlingsSchema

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

  private[evidence] def line(candidate: Event.Candidate): String =
    s"- [[${candidate.citekey.shown}]]${candidate.title.fold("")(t => s" — ${t.shown}")} · score ${candidate.score.shown} · ${candidate.status.shown}" +
      (if candidate.reasons.isEmpty then "" else s" — ${candidate.reasons.map(_.shown).mkString("; ")}")

