package com.histmersion.kernel.chimney

import com.histmersion.kernel.{Newtype, Refusal}
import io.github.iltotore.iron.constraint.any.Pure
import io.scalaland.chimney.partial.Result
import scala.quoted.{Expr, Quotes, Type}

final class NewtypePairs(using val quotes: Quotes):
  import quotes.reflect.*

  final case class Named(companion: Symbol, base: TypeRepr, constraint: TypeRepr):
    def shown: String = s"${companion.fullName.stripSuffix("$")} (${base.show} :| ${constraint.show})"

  enum Pair:
    case SameConstraint(from: Named, to: Named)
    case DifferentConstraints(from: Named, to: Named)
    case Unrelated

  private val newtypeClass = TypeRepr.of[Newtype[?, ?]].typeSymbol

  private def plain(tpe: TypeRepr): TypeRepr = tpe.widen.dealias match
    case AnnotatedType(underlying, _) => plain(underlying)
    case aliasFree                    => aliasFree

  def named(tpe: TypeRepr): Option[Named] =
    plain(tpe) match
      case reference: TypeRef if reference.name == "T" =>
        reference.qualifier match
          case companion: TermRef if companion.termSymbol.flags.is(Flags.Module) =>
            companion.baseType(newtypeClass) match
              case AppliedType(_, List(base, constraint)) =>
                Some(Named(companion = companion.termSymbol, base = base, constraint = constraint))
              case _ => None
          case _ => None
      case _ => None

  def pair[From: Type, To: Type]: Pair = (named(TypeRepr.of[From]), named(TypeRepr.of[To])) match
    case (Some(from), Some(to))
        if from.companion.fullName != to.companion.fullName && from.companion.name == to.companion.name
          && from.base =:= to.base =>
      if from.constraint =:= to.constraint then Pair.SameConstraint(from = from, to = to)
      else Pair.DifferentConstraints(from = from, to = to)
    case _ => Pair.Unrelated

  def judgesNothing(named: Named): Boolean = named.constraint =:= TypeRepr.of[Pure]

  private def lift(named: Named): Term = Select.unique(Ref(named.companion), "lift")

  def rewrapped[From: Type, To: Type](from: Named, to: Named, source: Expr[?]): Expr[To] =
    Select
      .unique(lift(to), "rewrapped")
      .appliedToType(plain(TypeRepr.of[From]))
      .appliedTo(source.asTerm)
      .appliedTo(lift(from))
      .asExprOf[To]

  def carried[From: Type, To: Type](from: Named, to: Named, source: Expr[?]): Expr[To] =
    Select
      .unique(lift(to), "carried")
      .appliedToTypes(List(plain(TypeRepr.of[From]), from.constraint))
      .appliedTo(source.asTerm)
      .appliedToArgs(List(lift(from), '{ <:<.refl[Pure] }.asTerm))
      .asExprOf[To]

  def parsed[From: Type, To: Type](from: Named, to: Named, source: Expr[?]): Expr[Result[To]] =
    val either = Select
      .unique(lift(to), "parsed")
      .appliedToTypes(List(plain(TypeRepr.of[From]), from.constraint))
      .appliedTo(source.asTerm)
      .appliedTo(lift(from))
      .asExprOf[Either[Refusal[To], To]]
    '{ NewtypeExtension.result($either) }

  def differentConstraints(from: Named, to: Named): String =
    s"""${from.shown} and ${to.shown} refine the same base with different constraints: only the same constraint, or
       |a target that judges nothing (Pure), converts with transformInto; into a constraint of its own, convert with
       |transformIntoPartial, or give the pair a Transformer.""".stripMargin
