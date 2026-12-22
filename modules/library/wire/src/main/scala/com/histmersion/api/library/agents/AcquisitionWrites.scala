package com.histmersion
package api.library.agents

import api.library.acquisition.Candidate
import kernel.boundary.json.NewtypeJson.given

import hearth.kindlings.jsoniterderivation.KindlingsJsonValueCodec

object AcquisitionWrites:
  final case class Seen(queued: Vector[Candidate.Id], seen: Vector[Candidate.Id]) derives KindlingsJsonValueCodec
  final case class Work(doi: Candidate.Doi, title: Candidate.Title, why: AcquisitionAnswer.Text)
      derives KindlingsJsonValueCodec
