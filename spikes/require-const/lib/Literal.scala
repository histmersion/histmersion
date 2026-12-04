package spike.kernel

import scala.quoted.*

object Literal:
  inline def require[A](inline value: A): Unit = ${ requireImpl('value) }

  def requireImpl[A: Type](value: Expr[A])(using Quotes): Expr[Unit] =
    import quotes.reflect.*
    value.asTerm.underlyingArgument match
      case quotes.reflect.Literal(_) => '{ () }
      case Typed(quotes.reflect.Literal(_), _) => '{ () }
      case other =>
        report.error(s"a newtype is built from a literal; parse ${other.show} through its companion instead", value)
        '{ () }
