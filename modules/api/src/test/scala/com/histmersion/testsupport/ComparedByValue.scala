package com.histmersion
package testsupport

import io.github.iltotore.iron.RefinedType
import munit.Compare

import com.histmersion.lint.{tolerated, LintRule}

object ComparedByValue:
  given comparedByValue: [A, B] => (byValue: ByValue[A, B]) => Compare[A, B] = new Compare[A, B]:
    override def isEqual(obtained: A, expected: B): Boolean = sameValue(obtained, expected)

  def sameValue(obtained: Any, expected: Any): Boolean =
    (obtained.asInstanceOf[Matchable], expected.asInstanceOf[Matchable]) match
      case (state: reflect.Enum, b: Boolean) => (state.ordinal == 0) == b
      case (b: Boolean, state: reflect.Enum) => (state.ordinal == 0) == b
      case (o: Tuple, e: Tuple)              => o.size == e.size && o.toList.zip(e.toList).forall(sameValue)
      case (o: Option[?], e: Option[?])      => o.size == e.size && o.zip(e).forall(sameValue)
      case (Left(o), Left(e))                => sameValue(o, e)
      case (Right(o), Right(e))              => sameValue(o, e)
      case (o: Map[?, ?], e: Map[?, ?])      =>
        val byKey = e.toMap[Any, Any]
        o.size == e.size && o.forall((k, v) => byKey.get(k).exists(sameValue(v, _)))
      case (o: Seq[?], e: Seq[?]) => o.size == e.size && o.zip(e).forall(sameValue)
      case (o, e)                 => o.equals(e)

  final class ByValue[A, B]

  trait SupertypeWithSubtype:
    given supertypeWithSubtype: [A, B] => (B <:< A) => ByValue[A, B] = ByValue()

  trait SubtypeWithSupertype extends SupertypeWithSubtype:
    given subtypeWithSupertype: [A, B] => (A <:< B) => ByValue[A, B] = ByValue()

  trait NewtypeWithBase extends SubtypeWithSupertype:
    given newtypeWithBase: [N, B] => (RefinedType.Mirror[N] { type BaseType = B }) => ByValue[N, B] = ByValue()
    given baseWithNewtype: [B, N] => (RefinedType.Mirror[N] { type BaseType = B }) => ByValue[B, N] = ByValue()

  trait StateWithBoolean extends NewtypeWithBase:
    given stateWithBoolean: [E <: reflect.Enum] => TwoCases[E] => ByValue[E, Boolean] = ByValue()
    given booleanWithState: [E <: reflect.Enum] => TwoCases[E] => ByValue[Boolean, E] = ByValue()

  trait Same extends StateWithBoolean:
    given same: [A] => ByValue[A, A] = ByValue()

  trait OneParameter extends Same:
    given oneParameter: [F[_], G[_], A, B] => (Related[F[Any], G[Any]], ByValue[A, B]) => ByValue[F[A], G[B]] =
      ByValue()

  trait TwoParameters extends OneParameter:
    given twoParameters: [F[_, _], G[_, _], A1, A2, B1, B2]
      => (Related[F[Any, Any], G[Any, Any]], ByValue[A1, B1], ByValue[A2, B2]) => ByValue[F[A1, A2], G[B1, B2]] =
      ByValue()

  object ByValue extends TwoParameters:
    given optionAlternatives: [O[x] <: Option[x], A, B] => ByValue[A, B] => ByValue[O[A], Some[B] | None.type] =
      ByValue()
    given eitherAlternatives: [E[l, r] <: Either[l, r], L1, R1, L2, R2]
      => (ByValue[L1, L2], ByValue[R1, R2]) => ByValue[E[L1, R1], Left[L2, Nothing] | Right[Nothing, R2]] =
      ByValue()
    given emptyTuples: ByValue[EmptyTuple, EmptyTuple] = ByValue()
    given tuples
        : [H1, T1 <: Tuple, H2, T2 <: Tuple] => (ByValue[H1, H2], ByValue[T1, T2]) => ByValue[H1 *: T1, H2 *: T2] =
      ByValue()

  final class Related[X, Y]

  @tolerated(LintRule.G9Prefix, "pending G9 (namespaces, not prefixes)")
  trait RelatedSupertype:
    given relatedSupertype: [X, Y] => (Y <:< X) => Related[X, Y] = Related()

  object Related extends RelatedSupertype:
    given relatedSubtype: [X, Y] => (X <:< Y) => Related[X, Y] = Related()
