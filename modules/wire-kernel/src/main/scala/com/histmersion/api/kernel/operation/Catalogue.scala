package com.histmersion.api.kernel.operation

trait Catalogue[Op[_, _]]:
  def operations: Vector[Catalogue.Declared[Op, ?, ?]]
  def operation[I, O](declared: Op[I, O]): Operation[I, O]

  def words[I, O](declared: Op[I, O]): Vector[Command.Word] = Command.Word.of(operation(declared).id)

  def guidance[I, O](declared: Op[I, O]): Option[Operation.Guidance] = None

  final def command[I, O](declared: Op[I, O] & Requires[?]): Command =
    Command.of(operation(declared), words(declared), declared.permission)

  final protected def declare[I, O](declared: Op[I, O] & Requires[?]): Catalogue.Declared[Op, I, O] =
    Catalogue.Declared[Op, I, O](declared)

object Catalogue:
  final case class Declared[Op[_, _], I, O](declared: Op[I, O] & Requires[?])
