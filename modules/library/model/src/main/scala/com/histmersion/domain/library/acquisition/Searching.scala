package com.histmersion
package domain.library.acquisition

import domain.kernel.problem.{Outcome, Problem as KernelProblem, Problems}
import kernel.Newtype

import io.github.iltotore.iron.constraint.any.Pure

import java.time.LocalDate

import scala.caps.SharedCapability

trait Searching extends SharedCapability:
  def authors(doi: Work.Doi): Either[Problems, Vector[Candidate.Subject]]
  def read(key: Candidate.WatchKey, since: LocalDate, limit: Searching.Limit): Either[Problems, Vector[Work]]

object Searching:
  final case class Addresses(europepmc: Scholarly.Address, arxiv: Scholarly.Address, core: Scholarly.Address)
  final class Known(works: Map[Candidate.WatchKey, Vector[Work]], authorIds: Map[Work.Doi, Vector[Candidate.Subject]])
      extends Searching:
    def authors(doi: Work.Doi): Either[Problems, Vector[Candidate.Subject]] = Right(
      authorIds.getOrElse(doi, Vector.empty)
    )
    def read(key: Candidate.WatchKey, since: LocalDate, limit: Limit): Either[Problems, Vector[Work]] = Right(
      works.getOrElse(key, Vector.empty).take(Limit.count(limit))
    )
  type Limit = Limit.T
  object Limit extends Newtype[Int, Pure]:
    private[acquisition] def count(limit: Limit): Int = unwrap(limit).max(1)

  enum Problem extends KernelProblem derives CanEqual:
    case Unknown(index: Candidate.Index)
    case Unconfigured(index: Candidate.Index)
    case Unasked(index: Candidate.Index)
    case Unreadable(index: Candidate.Index)
    case Answered(index: Candidate.Index, status: Scholarly.Status)
    def outcome: Outcome = this match
      case Unknown(_)                                  => Outcome.Usage
      case Unconfigured(_)                             => Outcome.Unavailable
      case Unasked(_) | Unreadable(_) | Answered(_, _) => Outcome.Unreachable
