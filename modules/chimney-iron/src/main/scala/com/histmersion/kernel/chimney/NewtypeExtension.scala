package com.histmersion.kernel.chimney

import com.histmersion.kernel.Refusal
import hearth.{MacroCommons, MacroCommonsScala3}
import hearth.fp.effect.MIO
import io.scalaland.chimney.integrations.ChimneyMacroExtension
import io.scalaland.chimney.internal.compiletime.DerivationError
import io.scalaland.chimney.internal.compiletime.derivation.transformer.ChimneyEngineExtensionApi
import io.scalaland.chimney.partial.Result

final class NewtypeExtension extends ChimneyMacroExtension:
  override def extend(engine: MacroCommons & ChimneyEngineExtensionApi): Unit = engine match
    case MacroCommonsScala3(scala3) => extendScala3(scala3)
    case _                          => ()

  private def extendScala3(engine: MacroCommonsScala3 & ChimneyEngineExtensionApi): Unit =
    import engine.*

    def converted[From, To](using From: Type[From], To: Type[To]): SpecialCasedTransformation[From, To] =
      new SpecialCasedTransformation[From, To]:
        override def specialCase(using context: SpecialCaseContext[From, To]): MIO[Option[DerivedExpr[To]]] =
          withQuotes { quotes ?=>
            val pairs = NewtypePairs(using quotes)
            pairs.pair[From, To] match
              case pairs.Pair.SameConstraint(from, to) =>
                specialCasedTotal(pairs.rewrapped[From, To](from, to, sourceOf(using context)))
              case pairs.Pair.DifferentConstraints(from, to) if pairs.judgesNothing(to) =>
                specialCasedTotal(pairs.carried[From, To](from, to, sourceOf(using context)))
              case pairs.Pair.DifferentConstraints(from, to) if isPartialContext(using context) =>
                specialCasedPartial(pairs.parsed[From, To](from, to, sourceOf(using context)))
              case pairs.Pair.DifferentConstraints(from, to) =>
                MIO.fail(DerivationError.PolicyViolation(pairs.differentConstraints(from, to)))
              case pairs.Pair.Unrelated => specialCaseYield[To]
          }

    registerSpecialCase(new SpecialCaseHandler:
      override def apply[From, To](using From: Type[From], To: Type[To]): Option[SpecialCasedTransformation[From, To]] =
        withQuotes { quotes ?=>
          val pairs = NewtypePairs(using quotes)
          pairs.pair[From, To] match
            case pairs.Pair.Unrelated => None
            case _                    => Some(converted[From, To])
        })

object NewtypeExtension:
  def result[T](parsed: Either[Refusal[T], T]): Result[T] =
    parsed.fold(
      refusal => Result.fromErrorString(s"${refusal.newtype.text}: ${refusal.reason.text}"),
      Result.fromValue
    )
