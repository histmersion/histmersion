package com.histmersion
package domain.catalogue.places.refinement

import domain.catalogue.places.Place
import domain.kernel.entity.Id
import domain.kernel.grant.Granted
import domain.kernel.problem.{Outcome, Problem as KernelProblem, Problems}
import kernel.Newtype
import util.jobs.Job
import util.nonempty.NonEmptyVector

import io.github.iltotore.iron.constraint.any.Pure
import io.github.iltotore.iron.constraint.numeric.Positive

import scala.caps.SharedCapability

object SiteType:
  type Item = Item.T
  object Item extends Newtype[String, Pure]:
    private[catalogue] def lifted(raw: String): Item = carry(raw)
    private[catalogue] def rawOf(value: Item.T): String = unwrap(value)

  enum Kind(val wire: Kind.Wire) derives CanEqual:
    case Settlement extends Kind(Kind.Wire("settlement"))
    case Villa extends Kind(Kind.Wire("villa"))
    case Fortification extends Kind(Kind.Wire("fortification"))
    case Sanctuary extends Kind(Kind.Wire("sanctuary"))
    case Burial extends Kind(Kind.Wire("burial"))
    case Mine extends Kind(Kind.Wire("mine"))
    case Port extends Kind(Kind.Wire("port"))
    case Infrastructure extends Kind(Kind.Wire("infrastructure"))
    case Theatre extends Kind(Kind.Wire("theatre"))
    case Findspot extends Kind(Kind.Wire("findspot"))
    case Cave extends Kind(Kind.Wire("cave"))
    case Palace extends Kind(Kind.Wire("palace"))
    case Monument extends Kind(Kind.Wire("monument"))
    case Shipwreck extends Kind(Kind.Wire("shipwreck"))
    case Tower extends Kind(Kind.Wire("tower"))
    case Bridge extends Kind(Kind.Wire("bridge"))
    case Aqueduct extends Kind(Kind.Wire("aqueduct"))

  object Kind:
    type Wire = Wire.T
    object Wire extends Newtype[String, Pure]
    def parse(value: Wire): Either[Problem, Kind] = values.find(_.wire == value).toRight(Problem.UnknownKind)

  type Count = Count.T
  object Count extends Newtype[Int, Pure]:
    private[catalogue] def lifted(raw: Int): Count = carry(raw)
    private[catalogue] def rawOf(value: Count.T): Int = unwrap(value)
    def pending(sites: Vector[Pending]): Count = carry(sites.size)

  final case class Pending(id: Place.Id, item: Item, imported: Option[Item])
  final case class Result(id: Place.Id, kind: Option[Kind])
  final case class Started(pending: Count, job: Option[Id[Job]])

  enum Apply derives CanEqual:
    case Apply, DryRun
  enum Refresh derives CanEqual:
    case Reuse, Refresh

  type Limit = Limit.T
  object Limit extends Newtype[Int, Positive]

  final case class Request(apply: Apply, refresh: Refresh, limit: Option[Limit])

  trait Runner extends SharedCapability:
    def start(request: Request)(using Granted.CatalogueWrite): Either[Problems, Started]

  object Runner:
    def unavailable: Runner = new Runner:
      def start(request: Request)(using Granted.CatalogueWrite): Either[Problems, Started] =
        Left(NonEmptyVector.one(Problem.Unavailable))

  enum Problem extends KernelProblem derives CanEqual:
    case Unavailable, MissingAnswers, UnknownKind
    def outcome: Outcome = Outcome.Fault
