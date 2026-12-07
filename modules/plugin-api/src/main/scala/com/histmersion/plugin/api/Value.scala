package com.histmersion.plugin.api

import com.histmersion.kernel.Newtype
import io.github.iltotore.iron.constraint.any.Pure
import scala.annotation.publicInBinary
import scala.caps.assumeSafe
import scala.language.experimental.captureChecking

@assumeSafe
abstract class Value[A](using name: Value.Name):
  @assumeSafe
  final protected class Wrapped extends Newtype[A, Pure](using summon, name.kernel):
    def of(raw: A): Wrapped.this.T = carry(raw)
    def plain(value: Wrapped.this.T): A = unwrap(value)

  protected val wrapped = new Wrapped
  opaque type T <: wrapped.T = wrapped.T

  inline def apply(inline literal: A): T =
    Newtype.Macros.requireLiteral(literal)
    of(literal)

  final def of(raw: A): T = wrapped.of(raw)
  final def typeName: Newtype.Name = wrapped.typeName

  extension (value: T) final def plain: A = wrapped.plain(value)

  given (base: Ordering[A]) => Ordering[T] = wrapped.given_Ordering_T
  given lift: Newtype.Lift[T, A, Pure] = wrapped.lift

@assumeSafe
object Value:
  @assumeSafe
  final class Name @publicInBinary private[Value] (val kernel: Newtype.Name)

  @assumeSafe
  object Name:
    inline given enclosing: Name = new Name(Newtype.Name.enclosing)
