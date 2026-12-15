package com.histmersion
package util.data.exchange

import domain.kernel.entity.Id
import domain.kernel.problem.Problems
import util.identity.Record

import scala.annotation.tailrec

final case class PlanRuns(runs: Vector[PlanRun]):
  def foreign: Vector[BundlePlan.Line] = runs.flatMap(_.foreign)
  def local: Vector[BundlePlan.Line] = runs.flatMap(_.local)
  def relabels: Map[PlanRelabels.Label, PlanRelabels.Label] = runs.flatMap(_.relabels.toVector).toMap
  def identities: Set[Id[Record]] = runs.flatMap(_.identities).toSet
  def matches(input: MergePlanner.Input): Vector[SourcePair] = runs.flatMap(_.matches(input))
  def sourceQuestions(context: PairQuestions): Vector[PlanQuestions.Issue] = runs.flatMap(_.sourceQuestions(context))
  def ownedQuestions(context: PairQuestions): Vector[PlanQuestions.Issue] = runs.flatMap(_.ownedQuestions(context))
  def rowQuestions(context: PairQuestions): Vector[PlanQuestions.Issue] = runs.flatMap(_.rowQuestions(context))
  def checked(issue: PlanQuestions.Issue, choice: PlanQuestions.Choice): Option[Either[Problems, Unit]] =
    runs.iterator.flatMap(_.checked(issue, choice)).nextOption()

  def projected: Either[Problems, Vector[PlanMerge.Entry]] = projected(PlanRuns.Projection.Import)
  def preview: Either[Problems, Vector[PlanMerge.Entry]] = projected(PlanRuns.Projection.Preview)
  private def projected(projection: PlanRuns.Projection): Either[Problems, Vector[PlanMerge.Entry]] =
    @tailrec def loop(rest: List[PlanRun], found: Vector[PlanMerge.Entry]): Either[Problems, Vector[PlanMerge.Entry]] =
      rest match
        case Nil         => Right(found)
        case run :: tail =>
          val entries = projection match
            case PlanRuns.Projection.Import  => run.projected
            case PlanRuns.Projection.Preview => run.preview
          entries match
            case Left(problems) => Left(problems)
            case Right(next)    => loop(tail, found ++ next)
    loop(runs.toList, Vector.empty)

  def localized(
      mapped: Map[Id[Record], Id[Record]],
      labels: Map[Id[Record], PlanRelabels.Label]
  ): Either[Problems, PlanRuns] =
    @tailrec def loop(rest: List[PlanRun], found: Vector[PlanRun]): Either[Problems, PlanRuns] = rest match
      case Nil         => Right(PlanRuns(found))
      case run :: tail =>
        run.localized(mapped, labels) match
          case Left(problems) => Left(problems)
          case Right(next)    => loop(tail, found :+ next)
    loop(runs.toList, Vector.empty)

  def relinked(citekeys: Map[PlanRelabels.Label, PlanRelabels.Label]): Either[Problems, PlanRuns] =
    @tailrec def loop(rest: List[PlanRun], found: Vector[PlanRun]): Either[Problems, PlanRuns] = rest match
      case Nil         => Right(PlanRuns(found))
      case run :: tail =>
        run.relinked(citekeys) match
          case Left(problems) => Left(problems)
          case Right(next)    => loop(tail, found :+ next)
    loop(runs.toList, Vector.empty)

  def first(context: PairQuestions, answers: PlanQuestions.Result): Either[Problems, PlanRuns.Changed] =
    decided(PlanRuns.Phase.First, context, answers)

  def merged(context: PairQuestions, answers: PlanQuestions.Result): Either[Problems, PlanRuns.Changed] =
    decided(PlanRuns.Phase.Remaining, context, answers)

  private def decided(
      phase: PlanRuns.Phase,
      context: PairQuestions,
      answers: PlanQuestions.Result
  ): Either[Problems, PlanRuns.Changed] =
    @tailrec def loop(
        rest: List[PlanRun],
        runs: Vector[PlanRun],
        found: PlanMerge
    ): Either[Problems, PlanRuns.Changed] = rest match
      case Nil         => Right(PlanRuns.Changed(PlanRuns(runs), found))
      case run :: tail =>
        val next = phase match
          case PlanRuns.Phase.First     => run.first(context, answers)
          case PlanRuns.Phase.Remaining => run.merged(context, answers)
        next match
          case Left(problems) => Left(problems)
          case Right(next)    => loop(tail, runs :+ next.next, found.followedBy(next.merge))
    loop(runs.toList, Vector.empty, PlanMerge.empty)

object PlanRuns:
  private enum Projection:
    case Import, Preview
  private enum Phase:
    case First, Remaining
  final case class Changed(next: PlanRuns, merge: PlanMerge)
