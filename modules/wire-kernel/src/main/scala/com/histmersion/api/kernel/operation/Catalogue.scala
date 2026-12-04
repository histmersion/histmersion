package com.histmersion.api.kernel.operation

trait Catalogue[Op[_, _]]:
  def operations: Vector[Catalogue.Declared[Op, ?, ?]]
  def operation[I, O](declared: Op[I, O]): Operation[I, O]

  final protected def declare[I, O](declared: Op[I, O]): Catalogue.Declared[Op, I, O] =
    Catalogue.Declared[Op, I, O](declared)

object Catalogue:
  final case class Declared[Op[_, _], I, O](declared: Op[I, O])
