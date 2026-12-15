package com.histmersion
package util.data.exchange

import domain.kernel.entity.Id
import kernel.Newtype
import util.identity.Record

import io.github.iltotore.iron.constraint.any.Pure

final case class PlanMatches(counts: PlanMatches.Counts, sources: Vector[PlanMatches.Source])

object PlanMatches:
  type Count = Count.T
  object Count extends Newtype[Int, Pure]:
    private[PlanMatches] def of(value: Int): Count = carry(value)

  final case class Counts(
      sources: Count,
      byUid: Count,
      byLedger: Count,
      byStrongKey: Count,
      byScore: Count,
      undecided: Count,
      unmatched: Count,
      deletedHere: Count
  )
  enum Method derives CanEqual:
    case StrongKey, Score, Unmatched
    def wire: PlanQuestions.Text = this match
      case StrongKey => PlanQuestions.Text("strongkey")
      case Score     => PlanQuestions.Text("score")
      case Unmatched => PlanQuestions.Text("unmatched")
  enum Outcome derives CanEqual:
    case AutoMerge, NeedsDecision, New, DeletedHere
    def wire: PlanQuestions.Text = this match
      case AutoMerge     => PlanQuestions.Text("auto-merge")
      case NeedsDecision => PlanQuestions.Text("needs-decision")
      case New           => PlanQuestions.Text("new")
      case DeletedHere   => PlanQuestions.Text("deleted-here")
  final case class Source(
      right: PlanQuestions.Side,
      left: Option[PlanQuestions.Side],
      method: Method,
      outcome: Outcome,
      score: Option[MatchWeights.Weight],
      rationale: Vector[PlanQuestions.Text],
      issue: Option[PlanQuestions.Id]
  )

  private[exchange] def of(input: MergePlanner.Input, fates: Map[Id[Record], SourceFate]): PlanMatches =
    val values = fates.values.toVector
    val counts = Counts(
      sources = Count.of(values.size),
      byUid = Count.of(values.count {
        case SourceFate.Same(_, SourceFate.Via.Uid) => true
        case SourceFate.Same(_, SourceFate.Via.Ledger) | SourceFate.Auto(_) | SourceFate.Gate(_, _) |
            SourceFate.Deleted | SourceFate.New =>
          false
      }),
      byLedger = Count.of(values.count {
        case SourceFate.Same(_, SourceFate.Via.Ledger) => true
        case SourceFate.Same(_, SourceFate.Via.Uid) | SourceFate.Auto(_) | SourceFate.Gate(_, _) | SourceFate.Deleted |
            SourceFate.New =>
          false
      }),
      byStrongKey = Count.of(values.count {
        case SourceFate.Auto(pair) => pair.method == SourcePair.Method.StrongKey
        case SourceFate.Same(_, _) | SourceFate.Gate(_, _) | SourceFate.Deleted | SourceFate.New => false
      }),
      byScore = Count.of(values.count {
        case SourceFate.Auto(pair) => pair.method == SourcePair.Method.Score
        case SourceFate.Same(_, _) | SourceFate.Gate(_, _) | SourceFate.Deleted | SourceFate.New => false
      }),
      undecided = Count.of(values.count {
        case SourceFate.Gate(_, _)                                                            => true
        case SourceFate.Same(_, _) | SourceFate.Auto(_) | SourceFate.Deleted | SourceFate.New => false
      }),
      unmatched = Count.of(values.count(_ == SourceFate.New)),
      deletedHere = Count.of(values.count(_ == SourceFate.Deleted))
    )
    val locals = input.runs.local.filter(_.kind == Kind.Source).map(row => row.uid -> row).toMap
    val sources = input.runs.foreign
      .filter(row => row.kind == Kind.Source && row.presence == BundlePlan.Presence.Live)
      .sortBy(row => row.label -> row.foreign.toString)
      .flatMap { row =>
        def left(pair: SourcePair): PlanQuestions.Side = pair.leftSide.getOrElse(
          PlanQuestions.Side(
            pair.left,
            locals.get(pair.left).fold(Text.label(pair.left))(_.label),
            Vector.empty
          )
        )
        def right(pair: Option[SourcePair]): PlanQuestions.Side = pair
          .flatMap(_.rightSide)
          .getOrElse(
            PlanQuestions.Side(row.foreign, row.label, Vector.empty)
          )
        fates(row.foreign) match
          case SourceFate.Same(_, _) => None
          case SourceFate.Deleted    =>
            Some(Source(right(None), None, Method.Unmatched, Outcome.DeletedHere, None, Vector.empty, None))
          case SourceFate.New =>
            Some(Source(right(None), None, Method.Unmatched, Outcome.New, None, Vector.empty, None))
          case SourceFate.Auto(pair) =>
            Some(
              Source(
                right(Some(pair)),
                Some(left(pair)),
                if pair.method == SourcePair.Method.StrongKey then Method.StrongKey else Method.Score,
                Outcome.AutoMerge,
                pair.score,
                pair.rationale,
                None
              )
            )
          case SourceFate.Gate(pair, issue) =>
            Some(
              Source(
                right(Some(pair)),
                Some(left(pair)),
                Method.Score,
                Outcome.NeedsDecision,
                pair.score,
                pair.rationale,
                Some(issue)
              )
            )
      }
    PlanMatches(counts, sources)

  private object Text extends Newtype[String, Pure]:
    def label(value: Id[Record]): PlanRelabels.Label = PlanRelabels.Label.lift.carried(carry(value.toString))
