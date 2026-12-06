package safety.castmacro

import scala.quoted.*

object Macro:
  inline def identity[A](inline value: A): A = ${ expansion[A]('value) }
  def expansion[A: Type](value: Expr[A])(using Quotes): Expr[A] = '{ $value.asInstanceOf[A] }
  inline def unchecked(value: Matchable): Boolean = ${ uncheckedExpansion('value) }
  def uncheckedExpansion(value: Expr[Matchable])(using Quotes): Expr[Boolean] =
    '{
      $value match
        case _: List[String] => true
        case _               => false
    }
  inline def forward(inline value: String): String = value
