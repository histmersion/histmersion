package com.histmersion
package util.data.exchange

import domain.kernel.entity.Id
import domain.kernel.problem.Problems
import util.identity.Record

import scala.annotation.tailrec

final case class PlanRuns(runs: Vector[PlanRun]):
  def foreign: Vector[BundlePlan.Line] = runs.flatMap(_.foreign)
  def local: Vector[BundlePlan.Line] = runs.flatMap(_.local)
  def matches: Vector[SourcePair] = runs.flatMap(_.matches)
  def sourceQuestions(context: PairQuestions): Vector[PlanQuestions.Issue] = runs.flatMap(_.sourceQuestions(context))
  def ownedQuestions(context: PairQuestions): Vector[PlanQuestions.Issue] = runs.flatMap(_.ownedQuestions(context))
  def rowQuestions(context: PairQuestions): Vector[PlanQuestions.Issue] = runs.flatMap(_.rowQuestions(context))
  def checked(issue: PlanQuestions.Issue, choice: PlanQuestions.Choice): Option[Either[Problems, Unit]] =
    runs.iterator.flatMap(_.checked(issue, choice)).nextOption()

  def replaced(lines: Vector[BundlePlan.Line]): Either[Problems, PlanRuns] =
    @tailrec def loop(rest: List[PlanRun], found: Vector[PlanRun]): Either[Problems, PlanRuns] = rest match
      case Nil         => Right(PlanRuns(found))
      case run :: tail =>
        run.replaced(lines) match
          case Left(problems) => Left(problems)
          case Right(next)    => loop(tail, found :+ next)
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

  def merged(context: PairQuestions, answers: PlanQuestions.Result): Either[Problems, PlanMerge] =
    @tailrec def loop(rest: List[PlanRun], found: PlanMerge): Either[Problems, PlanMerge] = rest match
      case Nil         => Right(found)
      case run :: tail =>
        run.merged(context, answers) match
          case Left(problems) => Left(problems)
          case Right(next)    => loop(tail, found.followedBy(next))
    loop(runs.toList, PlanMerge.empty)
