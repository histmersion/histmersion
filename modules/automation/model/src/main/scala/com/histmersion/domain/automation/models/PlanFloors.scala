package com.histmersion
package domain.automation.models

import domain.kernel.problem.Problems
import kernel.Newtype
import util.nonempty.NonEmptyVector

import io.github.iltotore.iron.constraint.any.Pure

final case class PlanFloors private (byWindow: Map[PlanFloors.Key, PlanFloors.Floor]) derives CanEqual:
  def of(window: PlanReading.Window, default: PlanFloors.Floor): PlanFloors.Floor =
    byWindow
      .get(PlanFloors.Key.of(s"${PlanReading.Limit.text(window.limit)}/${PlanReading.Kind.text(window.kind)}"))
      .orElse(byWindow.get(PlanFloors.Key.of(PlanReading.Kind.text(window.kind))))
      .getOrElse(default)

  def spec: PlanFloors.Spec =
    PlanFloors.Spec.of(
      byWindow.toVector
        .sortBy((key, _) => PlanFloors.Key.text(key))
        .map((key, floor) => s"${PlanFloors.Key.text(key)}=${PlanFloors.Floor.percent(floor)}")
        .mkString(", ")
    )

object PlanFloors:
  def empty: PlanFloors = PlanFloors(Map.empty)

  type Key = Key.T
  object Key extends Newtype[String, Pure]:
    private[models] def of(text: String): Key = carry(text)
    private[models] def text(key: Key): String = unwrap(key)

  type Floor = Floor.T
  object Floor extends Newtype[Int, Pure]:
    private[models] def percent(floor: Floor): Int = unwrap(floor)
    private[models] def of(percent: Int): Floor = carry(percent)

  type Spec = Spec.T
  object Spec extends Newtype[String, Pure]:
    private[models] def of(text: String): Spec = carry(text)

    def floors(spec: Spec): Either[Problems, PlanFloors] =
      val read = unwrap(spec).split(',').toVector.map(_.trim).filter(_.nonEmpty).map(entry)
      NonEmptyVector.from(read.collect { case Left(misread) => misread }) match
        case Some(problems) => Left(problems)
        case None           => Right(PlanFloors(read.collect { case Right(pair) => pair }.toMap))

    private def entry(written: String): Either[Misread, (Key, Floor)] =
      val examples = Misread.Text.all("five_hour=25", "claude/seven_day=20")
      written.indexOf('=') match
        case -1     => Left(Misread.Unreadable(Misread.What.Floor, Misread.Text.of(written), examples))
        case equals =>
          val window = written.substring(0, equals).trim
          val percent = written.substring(equals + 1).trim.stripSuffix("%").trim
          if window.isEmpty || window.exists(_.isWhitespace) then
            Left(Misread.Unreadable(Misread.What.Floor, Misread.Text.of(written), examples))
          else
            percent.toIntOption
              .filter(value => value >= 0 && value <= 100)
              .map(value => Key.of(window) -> Floor.of(value))
              .toRight(
                Misread.OutOfRange(
                  Misread.What.Floor,
                  Misread.Text.of(percent),
                  low = Some(Misread.Text.of("0")),
                  high = Some(Misread.Text.of("100"))
                )
              )
