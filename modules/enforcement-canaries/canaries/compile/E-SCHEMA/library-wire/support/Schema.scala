package sttp.tapir

final class Schema[T](val name: String)

object Schema:
  def apply[T](name: String): Schema[T] = new Schema[T](name)
