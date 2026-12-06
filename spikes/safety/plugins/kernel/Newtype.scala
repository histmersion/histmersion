package com.histmersion.kernel

import hearth.MacroCommonsScala3
import io.github.iltotore.iron.{:|, assume, autoRefine, refineEither, Constraint, RuntimeConstraint}
import io.github.iltotore.iron.constraint.any.Pure
import scala.annotation.publicInBinary
import scala.language.adhocExtensions
import scala.quoted.{Expr as Quoted, Quotes, Type as Typed}

trait Newtype[A, C](using constraint: RuntimeConstraint[A, C], name: Newtype.Name):
  opaque type T = A :| C

  inline def apply(inline literal: A)(using inline compileTime: Constraint[A, C]): T =
    Newtype.Macros.requireLiteral(literal)
    autoRefine[A, C](literal)

  protected inline def unwrap(value: T): A = value
  protected inline def wrap(refined: A :| C): T = refined
  final protected def refine(raw: A): Either[Refusal[T], T] =
    raw.refineEither[C].left.map(reason => Refusal(name, Refusal.Reason(reason)))
  final protected def carry(raw: A)(using pure: Pure =:= C): T =
    pure.substituteCo[[X] =>> A :| X](raw.assume[Pure])

  final private[kernel] def raw(value: T): A = value
  final private[kernel] def parse(raw: A): Either[Refusal[T], T] = refine(raw)

  final def typeName: Newtype.Name = name

  given CanEqual[T, T] = CanEqual.canEqualAny[T, T]
  given (base: Ordering[A]) => Ordering[T] = Ordering.by(raw)

  given lift: Newtype.Lift[T, A, C] = new Newtype.Lift[T, A, C](name):
    private[kernel] def raw(value: T): A = Newtype.this.raw(value)
    private[kernel] def parse(raw: A): Either[Refusal[T], T] = Newtype.this.parse(raw)
    private[kernel] def carry(raw: A)(using pure: Pure =:= C): T = Newtype.this.carry(raw)
    private[kernel] def refined(value: T): A :| C = value
    private[kernel] def wrapped(refined: A :| C): T = Newtype.this.wrap(refined)

object Newtype:
  abstract class Lift[T, A, C] private[kernel] (val typeName: Name):
    private[kernel] def raw(value: T): A
    private[kernel] def parse(raw: A): Either[Refusal[T], T]
    private[kernel] def carry(raw: A)(using pure: Pure =:= C): T
    private[kernel] def refined(value: T): A :| C
    private[kernel] def wrapped(refined: A :| C): T

    final def rewrapped[F](from: F)(using source: Lift[F, A, C]): T = wrapped(source.refined(from))

    final def carried[F, D](from: F)(using source: Lift[F, A, D], pure: Pure =:= C): T = carry(source.raw(from))

    final def parsed[F, D](from: F)(using source: Lift[F, A, D]): Either[Refusal[T], T] = parse(source.raw(from))

  final class Name @publicInBinary private[kernel] (val text: String) derives CanEqual:
    override def toString: String = text

  object Name:
    inline given enclosing: Name = ${ Macros.enclosingName }

  final class Macros(q: Quotes) extends MacroCommonsScala3(using q):
    import q.reflect.{Flags, Symbol}

    private given Quotes = q

    final private class Base[B](val tpe: Type[B], val codec: ExprCodec[B])

    private def bases: List[Base[?]] = List(
      Base(Typed.of[String], ExprCodec.StringExprCodec),
      Base(Typed.of[Int], ExprCodec.IntExprCodec),
      Base(Typed.of[Long], ExprCodec.LongExprCodec),
      Base(Typed.of[Double], ExprCodec.DoubleExprCodec),
      Base(Typed.of[Float], ExprCodec.FloatExprCodec),
      Base(Typed.of[Short], ExprCodec.ShortExprCodec),
      Base(Typed.of[Byte], ExprCodec.ByteExprCodec),
      Base(Typed.of[Char], ExprCodec.CharExprCodec),
      Base(Typed.of[Boolean], ExprCodec.BooleanExprCodec)
    )

    private def constantOf[A, B](value: Expr[A], base: Base[B])(using tpe: Type[A]): Option[Boolean] =
      Option.when(tpe =:= base.tpe)(base.codec.fromExpr(value.upcast[B](using tpe, base.tpe)).isDefined)

    def requireLiteral[A: Type](value: Expr[A]): Expr[Unit] =
      bases.view.flatMap(base => constantOf(value, base)).headOption match
        case Some(true)  => Expr(())
        case Some(false) =>
          Environment.reportErrorAndAbort(
            s"a newtype is built from a literal; parse ${value.plainPrint} through its companion instead"
          )
        case None =>
          Environment.reportErrorAndAbort(
            s"a newtype over ${Type[A].plainPrint} has no literals; parse the value through its companion instead"
          )

    def enclosingName: Expr[Name] =
      Iterator
        .iterate(Symbol.spliceOwner)(_.owner)
        .takeWhile(owner => !owner.isNoSymbol)
        .find(owner => owner.isClassDef && owner.flags.is(Flags.Module))
        .map(owner => owner.name.stripSuffix("$")) match
        case Some(name) =>
          val text = Expr(name)
          '{ new Name($text) }
        case None => Environment.reportErrorAndAbort("a newtype is the companion object of its type")

  object Macros:
    inline def requireLiteral[A](inline value: A): Unit = ${ requireLiteralExpansion('value) }

    def requireLiteralExpansion[A: Typed](value: Quoted[A])(using q: Quotes): Quoted[Unit] =
      Macros(q).requireLiteral(value)

    def enclosingName(using q: Quotes): Quoted[Name] = Macros(q).enclosingName
