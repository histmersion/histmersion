package com.histmersion
package domain.catalogue.stored

import domain.catalogue.events.Event

import com.github.plokhotnyuk.jsoniter_scala.core.writeToString
import hearth.kindlings.jsoniterderivation.KindlingsJsonValueCodec

final case class CandidatePassageJson(name: String, quote: String, start: Long, end: Long, context: String)
    derives KindlingsJsonValueCodec

object CandidatePassageJson:
  def of(passage: Event.Candidate.Passage): CandidatePassageJson =
    CandidatePassageJson(
      name = Event.Candidate.Passage.Name.rawOf(passage.name),
      quote = Event.Candidate.Passage.Quote.rawOf(passage.quote),
      start = Event.Candidate.Passage.Start.rawOf(passage.start),
      end = Event.Candidate.Passage.End.rawOf(passage.end),
      context = Event.Candidate.Passage.Context.rawOf(passage.context)
    )

  def written(passages: Vector[Event.Candidate.Passage]): String =
    writeToString(passages.map(of))(using summon[KindlingsJsonValueCodec[Vector[CandidatePassageJson]]])
