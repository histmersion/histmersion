package com.histmersion.util.nonempty.derivation

import com.histmersion.util.nonempty.NonEmptyVector
import hearth.{MacroCommons, MacroCommonsScala3, MacroTypedCommonsScala3}
import hearth.std.{ProviderResult, StandardMacroExtension, StdExtensions}
import scala.collection.Factory
import scala.collection.mutable.Builder
import scala.quoted.{Expr, Quotes, Type}

final class NonEmptyVectorProvider extends StandardMacroExtension:
  override def extend(ctx: MacroCommons & StdExtensions): Unit = ctx match
    case MacroCommonsScala3(scala3) => extendScala3(scala3)
    case _                          => ()

  private def extendScala3(engine: MacroCommons & StdExtensions & MacroTypedCommonsScala3): Unit =
    import engine.{IsCollection, IsCollectionOf, CtorLikeOf, Existential, withQuotes}

    def checked[A, E](builder: Expr[Builder[E, Vector[E]]])(using Quotes, Type[A], Type[E]): Expr[Either[String, A]] =
      '{
        NonEmptyVector.from($builder.result()).toRight("an empty list, where at least one element belongs")
      }.asExprOf[Either[String, A]]

    def collection[A, E](vectorOf: Type[A], element: Type[E], vector: Type[Vector[E]]): IsCollection[A] =
      given Type[A] = vectorOf
      given Type[E] = element
      Existential[[X] =>> IsCollectionOf[A, X], E](new IsCollectionOf[A, E]:
        override def asIterable(value: Expr[A]): Expr[Iterable[E]] = withQuotes { quotes ?=>
          '{ ${ value.asExprOf[NonEmptyVector[E]] }.toVector }
        }
        override def sizeHintForBuilder(value: Expr[A]): Option[Expr[Int]] = withQuotes { quotes ?=>
          Some('{ ${ value.asExprOf[NonEmptyVector[E]] }.length })
        }
        override type CtorResult = Vector[E]
        override val CtorResult: Type[CtorResult] = vector
        override def factory: Expr[Factory[E, CtorResult]] = withQuotes { quotes ?=>
          '{
            new Factory[E, Vector[E]]:
              override def newBuilder: Builder[E, Vector[E]] = Vector.newBuilder[E]
              override def fromSpecific(elements: IterableOnce[E]): Vector[E] = Vector.from(elements)
          }
        }
        override def build: CtorLikeOf[Builder[E, CtorResult], A] =
          CtorLikeOf.EitherStringOrValue(
            (builder: Expr[Builder[E, Vector[E]]]) => withQuotes(quotes ?=> checked[A, E](builder)),
            None
          ))

    IsCollection.registerProvider(new IsCollection.Provider:
      override def name: String = classOf[NonEmptyVectorProvider].getName

      override def parse[A](tpe: Type[A]): ProviderResult[IsCollection[A]] = withQuotes { quotes ?=>
        given Type[A] = tpe
        Type.of[A] match
          case '[NonEmptyVector[element]] =>
            ProviderResult.Matched(collection(tpe, Type.of[element], Type.of[Vector[element]]))
          case _ => skippedLazily("not a NonEmptyVector")
      })
