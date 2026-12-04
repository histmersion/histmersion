package spike.kernel

import io.github.iltotore.iron.*

trait Newtype[A, C](using RuntimeConstraint[A, C]):
  opaque type T = A :| C

  inline def apply(inline literal: A)(using inline constraint: Constraint[A, C]): T =
    Literal.require(literal)
    autoRefine(literal)

  protected def refine(raw: A): Either[String, T] = raw.refineEither[C]
