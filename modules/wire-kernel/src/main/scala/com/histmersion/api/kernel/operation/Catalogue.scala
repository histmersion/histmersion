package com.histmersion
package api.kernel.operation

trait Catalogue[Op[_, _]]:
  def operations: Vector[Catalogue.Declared[Op, ?, ?]]
  def operation[I, O](declared: Op[I, O]): Operation[I, O]

  def words[I, O](declared: Op[I, O]): Vector[Command.Word] = Command.Word.of(operation(declared).id)

  def guidance[I, O](declared: Op[I, O]): Option[Operation.Guidance] = None

  def projection[I, O](declared: Op[I, O]): Option[Projection] = None

  def toolArgument(parameter: Command.Parameter.Name): Command.Parameter.Name = parameter

  final def command[I, O](declared: Op[I, O] & Requires[?]): Command =
    Command.of(operation(declared), words(declared), declared.permission, projection(declared))

  final def requirements: Vector[Operation.Requirement] =
    operations.map { case Catalogue.Declared(declared) => requirement(declared) }

  private def requirement[I, O](declared: Op[I, O] & Requires[?]): Operation.Requirement =
    Operation.Requirement(operation(declared).id, declared.permission)

  final protected def declare[I, O](declared: Op[I, O] & Requires[?]): Catalogue.Declared[Op, I, O] =
    Catalogue.Declared[Op, I, O](declared)

object Catalogue:
  final case class Declared[Op[_, _], I, O](declared: Op[I, O] & Requires[?])
