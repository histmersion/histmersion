package com.histmersion
package domain.personal

import domain.kernel.entity.Id
import domain.kernel.principal.{Principal, User}
import domain.kernel.problem.{Outcome, Problem as KernelProblem, Problems}
import kernel.Newtype
import util.nonempty.NonEmptyVector

import io.github.iltotore.iron.constraint.any.Pure

import java.time.{Clock, Instant}
import java.time.temporal.ChronoUnit

object Personal:
  enum Owner derives CanEqual:
    case Local
    case Person(user: Id[User])

  object Owner:
    def of(principal: Principal): Either[Problems, Owner] = principal match
      case Principal.Local        => Right(Local)
      case Principal.Delegated    => Right(Local)
      case Principal.Person(user) => Right(Person(user))
      case Principal.Anonymous    => Left(NonEmptyVector.one(Problem.Anonymous))
      case Principal.System(_)    => Left(NonEmptyVector.one(Problem.Automated))

  type Time = Time.T
  object Time extends Newtype[Instant, Pure]:
    private[personal] def of(clock: Clock): Time = carry(clock.instant().truncatedTo(ChronoUnit.MICROS))

  enum Problem extends KernelProblem derives CanEqual:
    case Anonymous
    case Automated

    def outcome: Outcome = this match
      case Anonymous | Automated => Outcome.Refused
