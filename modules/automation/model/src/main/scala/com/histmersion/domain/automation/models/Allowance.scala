package com.histmersion
package domain.automation.models

import domain.kernel.problem.Problems
import kernel.Newtype
import util.nonempty.NonEmptyVector

import io.github.iltotore.iron.constraint.any.Pure

final case class Allowance private (target: Allowance.Target, limits: Vector[Limit], reserve: Allowance.Reserve)
    derives CanEqual:
  def states(spends: Vector[Spend], now: Spend.At): Vector[Limit.State] =
    limits.map(_.state(reserve, spends, now))

object Allowance:
  enum Target derives CanEqual:
    case Model(ref: ModelRef)
    case Provider(provider: ModelRef.Provider)

    private[models] def covers(ref: ModelRef): Boolean = this match
      case Model(model)       => model == ref
      case Provider(provider) => ref.provider == provider

    def wire: Target.Wire = Target.Wire.of(this)

  object Target:
    type Wire = Wire.T
    object Wire extends Newtype[String, Pure]:
      private[models] def of(target: Target): Wire = carry(target.text)
      def parsed(wire: Wire): Either[Misread, Target] = written(unwrap(wire))

    private[models] def written(raw: String): Either[Misread, Target] =
      val text = raw.trim
      if text.endsWith(":*") && text.length > 2 then
        Right(Provider(ModelRef.Provider.lift.carried(Misread.Text.of(text.dropRight(2).trim))))
      else ModelRef.Wire.parsed(ModelRef.Wire.lift.carried(Misread.Text.of(text))).map(Model(_))

  type Reserve = Reserve.T
  object Reserve extends Newtype[Int, Pure]:
    def none: Reserve = carry(0)
    private[models] def percent(reserve: Reserve): Int = unwrap(reserve)
    private[models] def of(percent: Int): Either[Misread, Reserve] =
      Either.cond(
        percent >= 0 && percent <= 99,
        carry(percent),
        Misread.OutOfRange(
          Misread.What.Reserve,
          Misread.Text.of(percent.toString),
          low = Some(Misread.Text.of("0")),
          high = Some(Misread.Text.of("99"))
        )
      )

  def of(target: Target, limits: Vector[Limit], reserve: Reserve): Either[Misread, Allowance] =
    val repeated = limits.groupBy(limit => (limit.measure, limit.window)).collectFirst {
      case (_, same) if same.length > 1 => same
    }
    repeated match
      case Some(same) =>
        Left(Misread.Repeated(Misread.What.Limit, Misread.Text.from(same(0).window.text)))
      case None => Reserve.of(Reserve.percent(reserve)).map(valid => Allowance(target, limits, valid))

  type Spec = Spec.T
  object Spec extends Newtype[String, Pure]:
    def allowances(spec: Spec): Either[Problems, Vector[Allowance]] =
      val read = unwrap(spec).split(';').toVector.map(_.trim).filter(_.nonEmpty).map(entry)
      NonEmptyVector.from(read.collect { case Left(problems) => problems.toVector }.flatten) match
        case Some(problems) => Left(problems)
        case None           =>
          val allowances = read.collect { case Right(allowance) => allowance }
          val targets = allowances.map(_.target)
          NonEmptyVector
            .from(
              targets
                .diff(targets.distinct)
                .distinct
                .map(target => Misread.Repeated(Misread.What.Target, Misread.Text.of(target.text)))
            )
            .toLeft(allowances)

    private def entry(written: String): Either[Problems, Allowance] =
      written.indexOf('=') match
        case -1 =>
          Left(
            NonEmptyVector.one(
              Misread.Unreadable(
                Misread.What.Allowance,
                Misread.Text.of(written),
                Misread.Text.all("claude-code:* = 5 usd/day")
              )
            )
          )
        case equals =>
          val items = written.substring(equals + 1).split(',').toVector.map(_.trim).filter(_.nonEmpty)
          val (reserves, limits) = items.partition(_.toLowerCase(java.util.Locale.ROOT).startsWith("reserve"))
          val target = Target.written(written.substring(0, equals))
          val reserve = reserves match
            case Vector()        => Right(Reserve.none)
            case Vector(written) => reserveOf(written.drop("reserve".length))
            case _               => Left(Misread.Repeated(Misread.What.Reserve, Misread.Text.of("reserve")))
          val read = limits.map(Limit.Spec.written)
          val problems = Vector(target.left.toOption, reserve.left.toOption).flatten ++
            read.collect { case Left(misread) => misread }
          NonEmptyVector.from(problems) match
            case Some(all) => Left(all)
            case None      =>
              (for
                at <- target
                kept <- reserve
                allowance <- of(at, read.collect { case Right(limit) => limit }, kept)
              yield allowance).left.map(NonEmptyVector.one)

    private def reserveOf(raw: String): Either[Misread, Reserve] =
      raw.trim
        .stripPrefix("=")
        .trim
        .stripSuffix("%")
        .trim
        .toIntOption
        .toRight(
          Misread.Unreadable(Misread.What.Reserve, Misread.Text.of(raw.trim), Misread.Text.all("reserve 20%"))
        )
        .flatMap(Reserve.of)

  extension (target: Target)
    private[models] def text: String = target match
      case Target.Model(ref)         => ModelRef.Wire.written(ref.wire)
      case Target.Provider(provider) => s"${ModelRef.Wire.text(provider)}:*"
