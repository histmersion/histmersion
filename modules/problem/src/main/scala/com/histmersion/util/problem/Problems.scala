package com.histmersion
package util.problem
import com.histmersion.util.nonempty.NonEmptyVector

type Problems = Problem | NonEmptyVector[Problem]

object Problems:

  def of(first: Problem, more: Problem*): Problems = NonEmptyVector.of(first, more*)

  def from(all: Vector[Problem]): Option[Problems] =
    NonEmptyVector.from(all).map(nev => if nev.size == 1 then nev.head else nev)

  def asOne(all: NonEmptyVector[Problem]): Problem =
    NonEmptyVector.toVector(all) match
      case Vector(only) => only
      case _            => Problem.Run.Failed(all)

  extension [A](inputs: Iterable[A])
    def traverseAll[B](check: A => Either[Problems, B]): Either[Problems, Vector[B]] =
      val checked = inputs.toVector.map(check)
      val failed: Option[Problems] = from(checked.collect { case Left(problems) => problems.toVector }.flatten)
      failed.toLeft(checked.collect { case Right(b) => b })
