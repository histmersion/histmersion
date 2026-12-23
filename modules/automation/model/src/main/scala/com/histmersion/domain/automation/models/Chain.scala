package com.histmersion
package domain.automation.models

import domain.kernel.problem.Problems
import kernel.Newtype
import util.nonempty.NonEmptyVector

import io.github.iltotore.iron.constraint.any.Pure

import scala.annotation.tailrec

final case class Chain private (models: Vector[ModelRef]) derives CanEqual:
  def choose(
      standing: ModelRef -> Chain.Standing,
      paid: ModelRef -> Chain.Paid,
      fallthrough: Chain.Fallthrough
  ): Chain.Choice =
    Chain
      .walk[Nothing](
        Chain.Walk(model => Right(standing(model)), paid, fallthrough),
        models,
        Vector.empty,
        Vector.empty,
        planHit = false
      )
      .fold[Chain.Choice](impossible => impossible, identity)

  def inspect(
      known: Map[ModelRef, Chain.Standing],
      paid: ModelRef -> Chain.Paid,
      fallthrough: Chain.Fallthrough
  ): Chain.Inspection =
    Chain
      .walk[ModelRef](
        Chain.Walk(model => known.get(model).toRight(model), paid, fallthrough),
        models,
        Vector.empty,
        Vector.empty,
        planHit = false
      )
      .fold(Chain.Inspection.Need(_), Chain.Inspection.Chosen(_))

object Chain:
  def empty: Chain = Chain(Vector.empty)

  def of(models: Vector[ModelRef]): Either[Problems, Chain] =
    NonEmptyVector
      .from(
        models
          .diff(models.distinct)
          .distinct
          .map(ref => Misread.Repeated(Misread.What.Model, Misread.Text.from(ref.wire)))
      )
      .toLeft(Chain(models))

  enum Fallthrough derives CanEqual:
    case Allowed, Refused

  enum Paid derives CanEqual:
    case Paid, Free

  enum PlanBlocked derives CanEqual:
    case Blocked, Clear

  enum Standing derives CanEqual:
    case Usable
    case Unready(why: Problems)
    case Unavailable(why: Problems)
    case Exhausted(why: Problems, freesAt: Option[Spend.At], held: Option[Billing.Pool], plan: PlanBlocked)

  enum Why derives CanEqual:
    case Unready(problems: Problems)
    case Unavailable(problems: Problems)
    case Exhausted(problems: Problems)
    case PlanOnly

  final case class Passed(model: ModelRef, why: Why) derives CanEqual

  final case class Frees(model: ModelRef, at: Spend.At) derives CanEqual

  enum Choice derives CanEqual:
    case Picked(model: ModelRef, passed: Vector[Passed])
    case Unusable(passed: Vector[Passed])
    case Exhausted(passed: Vector[Passed], frees: Option[Frees], held: Vector[Billing.Pool], plan: PlanBlocked)

  enum Inspection derives CanEqual:
    case Need(model: ModelRef)
    case Chosen(choice: Choice)

  final private case class Walk[E](
      standing: ModelRef -> Either[E, Standing],
      paid: ModelRef -> Paid,
      fallthrough: Fallthrough
  )

  final private case class Spent(passed: Passed, freesAt: Option[Spend.At], held: Option[Billing.Pool])

  @tailrec private def walk[E](
      by: Walk[E],
      rest: Vector[ModelRef],
      notReady: Vector[Passed],
      exhausted: Vector[Spent],
      planHit: Boolean
  ): Either[E, Choice] =
    rest.headOption match
      case None        => Right(ended(notReady, exhausted, planHit))
      case Some(model) =>
        val tail = rest.drop(1)
        if planHit && by.fallthrough == Fallthrough.Refused && by.paid(model) == Paid.Paid then
          walk(by, tail, notReady :+ Passed(model, Why.PlanOnly), exhausted, planHit)
        else
          by.standing(model) match
            case Left(needed)                 => Left(needed)
            case Right(Standing.Usable)       => Right(Choice.Picked(model, notReady ++ exhausted.map(_.passed)))
            case Right(Standing.Unready(why)) =>
              walk(by, tail, notReady :+ Passed(model, Why.Unready(why)), exhausted, planHit)
            case Right(Standing.Unavailable(why)) =>
              walk(by, tail, notReady :+ Passed(model, Why.Unavailable(why)), exhausted, planHit)
            case Right(Standing.Exhausted(why, freesAt, held, plan)) =>
              walk(
                by,
                tail,
                notReady,
                exhausted :+ Spent(Passed(model, Why.Exhausted(why)), freesAt, held),
                planHit || plan == PlanBlocked.Blocked
              )

  private def ended(notReady: Vector[Passed], exhausted: Vector[Spent], planHit: Boolean): Choice =
    if exhausted.isEmpty then Choice.Unusable(notReady)
    else
      Choice.Exhausted(
        passed = exhausted.map(_.passed) ++ notReady,
        frees = exhausted
          .collect { case Spent(passed, Some(at), _) => Frees(passed.model, at) }
          .minByOption(frees => Spend.At.instant(frees.at)),
        held = exhausted.flatMap(_.held).distinct,
        plan = if planHit then PlanBlocked.Blocked else PlanBlocked.Clear
      )

  type Spec = Spec.T
  object Spec extends Newtype[String, Pure]:
    def written(chain: Chain): Spec = carry(chain.models.map(model => unwrap(lift.carried(model.wire))).mkString(">"))

    def chain(spec: Spec): Either[Problems, Chain] =
      val parts = unwrap(spec).split('>').toVector.map(_.trim).filter(_.nonEmpty)
      val read = parts.map(part => ModelRef.Wire.parsed(ModelRef.Wire.lift.carried(Misread.Text.of(part))))
      NonEmptyVector.from(read.collect { case Left(misread) => misread }) match
        case Some(problems) => Left(problems)
        case None           => of(read.collect { case Right(ref) => ref })
