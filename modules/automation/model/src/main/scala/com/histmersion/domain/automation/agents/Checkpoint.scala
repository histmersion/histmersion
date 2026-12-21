package com.histmersion
package domain.automation.agents

import domain.automation.verified.lifecycle.Replay
import kernel.Newtype

import io.github.iltotore.iron.constraint.any.Pure

final case class Checkpoint(seq: Checkpoint.Seq, name: Checkpoint.Name, state: StepState, output: Checkpoint.Output)
    derives CanEqual

object Checkpoint:
  type Seq = Seq.T
  object Seq extends Newtype[Int, Pure]:
    def first: Seq = Seq(1)
    private[agents] def number(seq: Seq): Int = unwrap(seq)
    private[agents] def reserved(next: Seq, count: Int): Vector[Seq] =
      Vector.tabulate(Math.max(0, count))(offset => carry(unwrap(next) + offset))
    def after(seq: Seq): Seq = carry(unwrap(seq) + 1)
    given Ordering[Seq] = Ordering.by(unwrap)

  type Name = Name.T
  object Name extends Newtype[String, Pure]

  type Output = Output.T
  object Output extends Newtype[String, Pure]:
    private[agents] def encoded(json: String): Output = carry(json)
    private[agents] def text(output: Output): String = unwrap(output)
    private[agents] def collected(outputs: Vector[Output]): Option[Output] =
      Option.when(outputs.nonEmpty)(carry(outputs.map(unwrap).mkString("[", ",", "]")))

  enum Verdict[+A] derives CanEqual:
    case Fresh
    case Reuse(output: A)
    case Reordered(recorded: Name, asked: Name)
    case Unreadable(name: Name, why: Output)

  def replayed[A](found: Option[Checkpoint], asked: Name)(read: Output -> Either[Output, A]): Verdict[A] =
    val finished = found.filter(_.state == StepState.Done)
    val decoded = finished.filter(_.name == asked).map(record => read(record.output))
    val decision = Replay.of(
      Replay.Found(
        present = found.isDefined,
        finished = finished.isDefined,
        sameName = finished.exists(_.name == asked),
        readable = decoded.exists(_.isRight)
      )
    )
    (decision, finished, decoded) match
      case (Replay.Reuse, _, Some(Right(output)))  => Verdict.Reuse(output)
      case (Replay.Reordered, Some(record), _)     => Verdict.Reordered(recorded = record.name, asked = asked)
      case (Replay.Unreadable, _, Some(Left(why))) => Verdict.Unreadable(asked, why)
      case _                                       => Verdict.Fresh
