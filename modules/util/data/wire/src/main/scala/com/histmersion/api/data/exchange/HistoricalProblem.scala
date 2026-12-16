package com.histmersion
package api.data.exchange

import api.kernel.problem.Problem
import kernel.Newtype
import kernel.boundary.json.NewtypeJson.given
import kernel.boundary.json.WireConfig.Strict.given

import com.github.plokhotnyuk.jsoniter_scala.core.readFromString
import hearth.kindlings.jsoniterderivation.KindlingsJsonValueCodec
import hearth.kindlings.jsoniterderivation.annotations.named
import hearth.kindlings.tapirschemaderivation.KindlingsSchema
import io.github.iltotore.iron.constraint.any.Pure
import sttp.tapir.Schema.annotations.encodedName

import scala.util.Try

@encodedName("MergeHistoricalProblem")
final case class HistoricalProblem(
    group: Problem.Group,
    @named("case") kind: Problem.Case,
    data: HistoricalProblem.Data,
    text: Problem.Text
) derives KindlingsJsonValueCodec,
      KindlingsSchema

object HistoricalProblem:
  type Payload = Payload.T
  object Payload extends Newtype[String, Pure]:
    def read(group: Problem.Group, kind: Problem.Case, payload: Payload): Option[Data] =
      (group, kind) match
        case (g, k)
            if (g == Problem.Group("Unclassified") && k == Problem.Case("Unclassified")) ||
              (g == Problem.Group("Stored") && k == Problem.Case("Unrecognised")) =>
          Try(readFromString[Text](unwrap(payload))).toOption.map(Data.Message(_))
        case (g, k) if g == Problem.Group("Conflict") && k == Problem.Case("Held") =>
          Try(readFromString[Held](unwrap(payload))).toOption.map(Data.Held(_))
        case (g, k) if g == Problem.Group("Invalid") && k == Problem.Case("Unknown") =>
          Try(readFromString[Unknown](unwrap(payload))).toOption.map(Data.Unknown(_))
        case _ => None

  enum Data derives KindlingsJsonValueCodec, KindlingsSchema:
    case Message(value: Text)
    case Held(value: HistoricalProblem.Held)
    case Unknown(value: HistoricalProblem.Unknown)

  @encodedName("MergeHistoricalText")
  final case class Text(text: Merge.Text) derives KindlingsJsonValueCodec, KindlingsSchema

  @encodedName("MergeHistoricalHeld")
  final case class Held(subject: Merge.Text, hold: Hold) derives KindlingsJsonValueCodec, KindlingsSchema

  enum Hold derives KindlingsJsonValueCodec, KindlingsSchema:
    case Open
    case SameWork(here: Merge.Text, basis: Merge.Text)
    case Folds(gate: Merge.Text, decided: Merge.Text, into: Merge.Text)
    case Merges, Renames, Renumbers
    case Carries(decided: Merge.Text)
    case Stale
    case Conditional(on: Merge.Text, when: Merge.Text, now: Option[Merge.Text])
    case Collides
    case PlanChanged(sent: Merge.Text)
    case TextNotSent(decided: Merge.Text)
    case CitekeyOfAnother(citekey: Merge.Text)
    case CitekeyTaken(citekey: Merge.Text)
    case StoredAs(citekey: Merge.Text)
    case Focus(goal: Merge.Text)

  @encodedName("MergeHistoricalUnknown")
  final case class Unknown(typeName: Merge.Text, raw: Merge.Text, known: Vector[Merge.Text], at: Vector[Merge.Text])
      derives KindlingsJsonValueCodec,
        KindlingsSchema
