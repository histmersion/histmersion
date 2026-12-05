package com.histmersion.domain.library.sources

import com.histmersion.domain.kernel.problem.{Outcome, Problem as KernelProblem, Problems}
import com.histmersion.domain.library.Citekey
import com.histmersion.domain.library.findings.Finding
import com.histmersion.util.nonempty.NonEmptyVector

final case class Rename private (from: Citekey, to: Citekey):
  def finding(id: Finding.Id): Option[Finding.Id] = id.renamed(from = from, to = to)

  def shortForms: Vector[Citekey] = from.shortForms

object Rename:
  def of(from: Citekey, to: Citekey): Either[Problems, Rename] =
    if to == from then Left(NonEmptyVector.one(Problem.Same(to)))
    else if !to.linkShaped then Left(NonEmptyVector.one(Problem.NotLinkShaped(to)))
    else Right(new Rename(from = from, to = to))

  enum Problem extends KernelProblem derives CanEqual:
    case Same(citekey: Citekey)
    case NotLinkShaped(citekey: Citekey)
    case Taken(citekey: Citekey)
    case Former(former: Citekey, current: Citekey)
    case Aliased(name: Citekey, other: Citekey)
    case Collides(id: Finding.Id, citekey: Citekey)

    def outcome: Outcome = this match
      case Same(_)          => Outcome.Usage
      case NotLinkShaped(_) => Outcome.Usage
      case Taken(_)         => Outcome.Conflict
      case Former(_, _)     => Outcome.Usage
      case Aliased(_, _)    => Outcome.Conflict
      case Collides(_, _)   => Outcome.Conflict
