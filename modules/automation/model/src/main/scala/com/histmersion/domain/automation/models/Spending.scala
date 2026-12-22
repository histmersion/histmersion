package com.histmersion
package domain.automation.models

import domain.kernel.database.ReadTx
import domain.kernel.problem.{Outcome, Problem as KernelProblem, Problems}
import util.nonempty.NonEmptyVector

final case class Spending(
    budgets: Budgets,
    allowances: Vector[Allowance],
    unreadable: Vector[Allowance.Target.Wire],
    prices: Map[ModelRef.Model, Price],
    logins: PlanPool.Logins
):
  def caps: Vector[Admissions.Cap] =
    Vector(
      Admissions.Cap(
        Spending.daily,
        Measure.Usd,
        Admissions.Units.cap(Measure.Usd, Budgets.Usd.amount(budgets.dailyUsd)),
        Some(Window.Day)
      ),
      Admissions.Cap(
        Spending.monthly,
        Measure.Usd,
        Admissions.Units.cap(Measure.Usd, Budgets.Usd.amount(budgets.monthlyUsd)),
        Some(Window.Month)
      )
    ) ++ allowances.flatMap(allowance =>
      allowance.limits.map(limit =>
        Admissions.Cap(
          Spending.limitKey(allowance.target, limit),
          limit.measure,
          Admissions.Units.cap(
            limit.measure,
            Limit.Amount.value(limit.amount) * (100 - Allowance.Reserve.percent(allowance.reserve)) / 100
          ),
          Some(limit.window)
        )
      )
    )

  def billing(ref: ModelRef): Either[Problems, Billing] =
    PlanPool.of(ref, logins) match
      case Some(plan) => Right(Billing.Plan(plan.pool))
      case None       =>
        prices.get(ref.model).map(Billing.Metered(_)).toRight(NonEmptyVector.one(Spending.Problem.Unpriced(ref)))

  def terms(ref: ModelRef): Either[Problems, ReservingClient.Terms] =
    billing(ref).map(ReservingClient.Terms(_, budgets.overhead))

  def counted(
      ref: ModelRef,
      kind: Spending.Kind,
      run: Option[Budgets.Run]
  ): Either[Problems, Vector[ReservingClient.Counted]] =
    for
      billed <- billing(ref)
      _ <- unblocked(ref)
      claims <- (billed, kind) match
        case (Billing.Plan(_), _)                     => Right(Vector.empty)
        case (Billing.Metered(_), Spending.Kind.Step) =>
          Left(NonEmptyVector.one(Spending.Problem.UnboundedStep(ref)))
        case (Billing.Metered(_), Spending.Kind.Turns) =>
          Right(
            Vector(ReservingClient.Counted.Usd(Spending.daily), ReservingClient.Counted.Usd(Spending.monthly)) ++
              allowances
                .filter(_.target.covers(ref))
                .flatMap(allowance =>
                  allowance.limits.map(limit =>
                    limit.measure match
                      case Measure.Tokens => ReservingClient.Counted.Tokens(Spending.limitKey(allowance.target, limit))
                      case Measure.Usd    => ReservingClient.Counted.Usd(Spending.limitKey(allowance.target, limit))
                  )
                ) ++
              run.toVector.flatMap(open =>
                Vector(
                  ReservingClient.Counted.BudgetTokens(Spending.runTokens(open.id), budgets.cacheRead),
                  ReservingClient.Counted.Usd(Spending.runUsd(open.id))
                )
              )
          )
    yield claims

  def runCaps(run: Budgets.Run): Vector[Admissions.Cap] =
    Vector(
      Admissions.Cap(
        Spending.runTokens(run.id),
        Measure.Tokens,
        Admissions.Units.tokens(run.caps.tokens),
        None
      ),
      Admissions.Cap(
        Spending.runUsd(run.id),
        Measure.Usd,
        Admissions.Units.cap(Measure.Usd, Budgets.Usd.amount(run.caps.usd)),
        None
      )
    )

  def entries(step: Spending.Step): Vector[Admissions.Entry] =
    ModelRef.Wire.parsed(step.model).toOption.flatMap(ref => billing(ref).toOption.map(ref -> _)) match
      case None                            => usd(step, Vector(Spending.daily, Spending.monthly))
      case Some((_, Billing.Plan(_)))      => Vector.empty
      case Some((ref, Billing.Metered(_))) =>
        val covering = allowances.filter(_.target.covers(ref))
        usd(step, Vector(Spending.daily, Spending.monthly)) ++
          covering
            .flatMap(allowance =>
              allowance.limits.map(limit =>
                Admissions.Entry(
                  Spending.limitKey(allowance.target, limit),
                  step.at,
                  limit.measure match
                    case Measure.Tokens => Admissions.Units.tokens(step.usage.input + step.usage.output)
                    case Measure.Usd    => Admissions.Units.usd(step.usd)
                )
              )
            )
            .filter(entry => Admissions.Units.count(entry.units) > 0)

  def since(now: Spend.At): Spend.At =
    caps.flatMap(_.window).map(_.earliest(now)).minByOption(Spend.At.instant).getOrElse(now)

  def history(steps: Vector[Spending.Step]): Vector[Admissions.Entry] = steps.flatMap(entries)

  def runHistory(run: Budgets.RunId, steps: Vector[Spending.Step]): Either[Problems, Vector[Admissions.Entry]] =
    steps.foldLeft[Either[Problems, Vector[Admissions.Entry]]](Right(Vector.empty)) { (before, step) =>
      for
        entries <- before
        ref <- ModelRef.Wire.parsed(step.model).left.map(NonEmptyVector.one(_))
        billed <- billing(ref)
      yield entries ++ (billed match
        case Billing.Plan(_)    => Vector.empty
        case Billing.Metered(_) =>
          Vector(
            Admissions.Entry(Spending.runTokens(run), step.at, Admissions.Units.budget(step.usage, budgets.cacheRead)),
            Admissions.Entry(Spending.runUsd(run), step.at, Admissions.Units.usd(step.usd))
          ).filter(entry => Admissions.Units.count(entry.units) > 0))
    }

  private def usd(step: Spending.Step, keys: Vector[Admissions.Cap.Key]): Vector[Admissions.Entry] =
    val units = Admissions.Units.usd(step.usd)
    if Admissions.Units.count(units) > 0 then keys.map(Admissions.Entry(_, step.at, units)) else Vector.empty

  private def unblocked(ref: ModelRef): Either[Problems, Unit] =
    NonEmptyVector
      .from(
        unreadable
          .filter(wire => Allowance.Target.Wire.parsed(wire).toOption.forall(_.covers(ref)))
          .map(wire => Spending.Problem.Unreadable(ref, wire))
      )
      .toLeft(())

object Spending:
  def of(
      budgets: Budgets,
      logins: PlanPool.Logins,
      settings: ModelSettings,
      defaults: ModelSettings.Defaults
  ): Either[Problems, Spending] =
    defaults.prices.map { prices =>
      val inEffect = settings.allowancesIn(defaults).map(_.value)
      Spending(
        budgets,
        inEffect.collect { case ModelSettings.Saved(_, Right(allowance)) => allowance },
        inEffect.collect { case ModelSettings.Saved(target, Left(_)) => target },
        prices,
        logins
      )
    }

  enum Kind derives CanEqual:
    case Turns, Step

  final case class Step(model: ModelRef.Wire, at: Spend.At, usage: Usage, usd: Price.Usd) derives CanEqual

  trait History:
    def since(at: Spend.At)(using ReadTx): Either[Problems, Vector[Step]]

  enum Problem extends KernelProblem derives CanEqual:
    case Unpriced(ref: ModelRef)
    case UnboundedStep(ref: ModelRef)
    case Unreadable(ref: ModelRef, target: Allowance.Target.Wire)
    case Unconfigured

    def outcome: Outcome = this match
      case Unpriced(_) | Unreadable(_, _) => Outcome.Usage
      case UnboundedStep(_)               => Outcome.Refused
      case Unconfigured                   => Outcome.Unavailable

  def daily: Admissions.Cap.Key = Admissions.Cap.Key("daily-usd")
  def monthly: Admissions.Cap.Key = Admissions.Cap.Key("monthly-usd")

  private[models] def runTokens(run: Budgets.RunId): Admissions.Cap.Key =
    Admissions.Cap.Key.lift.carried(Misread.Text.of(s"run ${ModelRef.Wire.text(run)} tokens"))

  private[models] def runUsd(run: Budgets.RunId): Admissions.Cap.Key =
    Admissions.Cap.Key.lift.carried(Misread.Text.of(s"run ${ModelRef.Wire.text(run)} usd"))

  private[models] def limitKey(target: Allowance.Target, limit: Limit): Admissions.Cap.Key =
    Admissions.Cap.Key.lift.carried(
      Misread.Text.of(
        s"allowance ${target.text} ${Measure.word(limit.measure)}/${ModelRef.Wire.text(limit.window.text)}"
      )
    )
