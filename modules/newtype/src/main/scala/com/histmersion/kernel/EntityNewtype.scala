package com.histmersion.kernel

import io.github.iltotore.iron.{:|, assume, refineEither, RuntimeConstraint}
import io.github.iltotore.iron.constraint.any.Pure

trait EntityNewtype[A, C](using constraint: RuntimeConstraint[A, C], name: Newtype.Name):
  opaque type T[E] = A :| C

  protected inline def unwrap[E](value: T[E]): A = value
  final protected def refine[E](raw: A): Either[Refusal[T[E]], T[E]] =
    raw.refineEither[C].left.map(reason => Refusal(name, Refusal.Reason(reason)))
  final protected def carry[E](raw: A)(using pure: Pure =:= C): T[E] =
    pure.substituteCo[[X] =>> A :| X](raw.assume[Pure])

  final private[kernel] def raw[E](value: T[E]): A = value
  final private[kernel] def parse[E](raw: A): Either[Refusal[T[E]], T[E]] = refine(raw)

  final def typeName: Newtype.Name = name

  given [E] => CanEqual[T[E], T[E]] = CanEqual.canEqualAny[T[E], T[E]]
  given [E] => (base: Ordering[A]) => Ordering[T[E]] = Ordering.by(raw)

  given lift: [E] => Newtype.Lift[T[E], A, C] = new Newtype.Lift[T[E], A, C](name):
    private[kernel] def raw(value: T[E]): A = EntityNewtype.this.raw(value)
    private[kernel] def parse(raw: A): Either[Refusal[T[E]], T[E]] = EntityNewtype.this.parse(raw)
    private[kernel] def carry(raw: A)(using pure: Pure =:= C): T[E] = EntityNewtype.this.carry(raw)
    private[kernel] def refined(value: T[E]): A :| C = value
    private[kernel] def wrapped(refined: A :| C): T[E] = refined
