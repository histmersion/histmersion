package com.histmersion
package api.library.acquisition

import api.kernel.WireConfig.given
import api.kernel.problem.Problem
import kernel.Newtype
import kernel.boundary.json.NewtypeJson.given
import util.nonempty.NonEmptyVector

import hearth.kindlings.jsoniterderivation.KindlingsJsonValueCodec
import hearth.kindlings.tapirschemaderivation.KindlingsSchema
import io.github.iltotore.iron.constraint.any.Pure

object Research:
  type Who = Who.T
  object Who extends Newtype[String, Pure]
  type Kind = Kind.T
  object Kind extends Newtype[String, Pure]
  type Generation = Generation.T
  object Generation extends Newtype[String, Pure]
  type Provider = Provider.T
  object Provider extends Newtype[String, Pure]
  type Url = Url.T
  object Url extends Newtype[String, Pure]
  type Licence = Licence.T
  object Licence extends Newtype[String, Pure]

  final case class Totals(owner: Candidate.Count, agents: Candidate.Count)
      derives KindlingsJsonValueCodec,
        KindlingsSchema
  final case class State(totals: Totals, items: Vector[Item], at: Worklist.At)
      derives KindlingsJsonValueCodec,
        KindlingsSchema

  enum Item derives KindlingsJsonValueCodec, KindlingsSchema:
    case Acquisition(
        item: Worklist.Id,
        text: Worklist.Text,
        verdict: Verdict,
        last: Option[Worklist.At],
        tries: Worklist.Tries,
        creator: Option[Worklist.Creation],
        goal: Option[Worklist.Goal]
    )

  enum Verdict derives KindlingsJsonValueCodec, KindlingsSchema:
    case Unchecked(due: Worklist.At)
    case Converting(source: Option[Provider])
    case Retrying(failures: Candidate.Count, next: Worklist.At, last: Vector[Problem])
    case Stuck(failures: Candidate.Count, since: Worklist.At, last: Vector[Problem])
    case ManualDownload(url: Option[Url])
    case Borrow
    case NoFreeCopy(recheck: Worklist.At)
    case NoIdentifier

  final case class History(item: Worklist.Id, text: Worklist.Text, verdict: Verdict, attempts: Vector[Attempt])
      derives KindlingsJsonValueCodec,
        KindlingsSchema
  final case class Attempt(
      at: Worklist.At,
      trigger: Trigger,
      generation: Generation,
      outcome: Outcome,
      answers: Vector[Answer],
      oa: Option[Oa]
  ) derives KindlingsJsonValueCodec,
        KindlingsSchema
  enum Outcome derives KindlingsJsonValueCodec, KindlingsSchema:
    case Closed(citekey: Worklist.Label)
    case Fetched(source: Provider)
    case NoCopy
    case Failed(why: NonEmptyVector[Problem])
    case OldCheck(note: Option[Worklist.Reason], checks: Worklist.Tries)
  enum Trigger derives KindlingsJsonValueCodec, KindlingsSchema:
    case PersonIngest, WatcherBacklog, Recheck, OldCheck
  enum Said derives KindlingsJsonValueCodec, KindlingsSchema:
    case NoIdentifier, NotHeld, Unanswered, RateLimited, Unconfigured, BotChallenge, LendingOnly, NoEntitlement,
      LicenceForbids
  enum Scripts derives KindlingsJsonValueCodec, KindlingsSchema:
    case Allowed, Refused
  final case class Answer(fetcher: Provider, said: Said, why: Problem) derives KindlingsJsonValueCodec, KindlingsSchema
  final case class Oa(
      status: Option[Worklist.Status],
      url: Option[Url],
      licence: Option[Licence],
      scripts: Scripts
  ) derives KindlingsJsonValueCodec,
        KindlingsSchema
