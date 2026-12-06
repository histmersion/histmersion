package com.histmersion.domain.library.citations

import com.histmersion.domain.kernel.creator.Creator
import com.histmersion.domain.kernel.database.ReadTx
import com.histmersion.domain.kernel.problem.Problems
import com.histmersion.domain.kernel.time.Year
import com.histmersion.domain.library.Citekey
import com.histmersion.kernel.Newtype
import io.github.iltotore.iron.constraint.any.Pure
import java.time.Instant
import java.time.temporal.ChronoUnit

final case class Edge(from: Citekey, to: Citekey, kind: Edge.Kind, creator: Creator, created: Option[Edge.Time])

object Edge:
  enum Kind derives CanEqual:
    case Challenges, Cites, CompilationOf, Confirms, FoundationalFor, References, Refutes, ReviewOf, SupersededBy,
      Supersedes, Updates, Verifies

    def stance: Stance = this match
      case Challenges | Refutes | Updates | SupersededBy => Stance.Disagrees
      case References | Supersedes | Confirms | Cites | FoundationalFor | CompilationOf | ReviewOf | Verifies =>
        Stance.Other

  object Kind:
    given Ordering[Kind] = Ordering.by(_.ordinal)

  enum Stance derives CanEqual:
    case Disagrees, Other

  type Name = Name.T
  object Name extends Newtype[String, Pure]

  type Time = Time.T
  object Time extends Newtype[Instant, Pure]:
    extension (time: Time) def toTheSecond: Time = carry(unwrap(time).truncatedTo(ChronoUnit.SECONDS))

  final case class Unresolved(from: Citekey, to: Name, kind: Kind, creator: Creator)

  trait Repository:
    def neighbors(citekey: Citekey, kinds: Set[Kind])(using ReadTx): Either[Problems, Vector[Neighbor]]
    def cited(citekeys: Set[Citekey])(using ReadTx): Either[Problems, Vector[Cited]]
    def touching(citekeys: Set[Citekey])(using ReadTx): Either[Problems, Vector[Cited.Graph.Link]]
    def disagreements(about: Option[Citekey], since: Option[Year])(using
        ReadTx
    ): Either[Problems, Vector[Contradiction]]
    def disputed(using ReadTx): Either[Problems, Vector[Contradiction]]
