package spike.kernel

import io.github.iltotore.iron.*

trait Newtype[A, C](using RuntimeConstraint[A, C]):
  opaque type T = A :| C

  inline def apply(inline literal: A)(using inline constraint: Constraint[A, C]): T = autoRefine(literal)

  protected inline def unwrap(value: T): A = value
  protected inline def wrap(refined: A :| C): T = refined
  protected def refine(raw: A): Either[String, T] = raw.refineEither[C]

  private[kernel] final def raw(value: T): A = value
  private[kernel] final def parse(raw: A): Either[String, T] = refine(raw)

  given CanEqual[T, T] = CanEqual.derived
