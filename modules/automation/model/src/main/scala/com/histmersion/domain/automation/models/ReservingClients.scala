package com.histmersion
package domain.automation.models

import domain.kernel.problem.Problems
import util.nonempty.NonEmptyVector

import java.time.Clock

import scala.caps.SharedCapability

final class ReservingClients(
    clients: ModelClients,
    admissions: Admissions,
    settings: ReservingClients.Settings,
    run: Option[Budgets.Run],
    clock: Clock
) extends ModelClients:
  def client(ref: ModelRef): Either[Problems, ModelClient] =
    admissions.ready match
      case Left(problems) => Left(problems)
      case Right(_)       => selected(ref)

  private def selected(ref: ModelRef): Either[Problems, ModelClient] =
    settings.spending match
      case Left(problems)  => Left(problems)
      case Right(spending) =>
        admissions.configure(spending.caps)
        run.foreach(open => admissions.include(spending.runCaps(open)))
        clients.client(ref) match
          case Left(problems)            => Left(problems)
          case Right(step: StepClient)   => spending.counted(ref, Spending.Kind.Step, run).map(_ => step)
          case Right(turns: ModelClient) =>
            val priced = spending
              .counted(ref, Spending.Kind.Turns, run)
              .flatMap(counted => spending.terms(ref).map(terms => (counted, terms)))
            priced match
              case Left(problems)          => Left(problems)
              case Right((counted, terms)) => Right(ReservingClient(turns, admissions, counted, terms, clock))

  def providers: Either[Problems, Vector[ModelClients.Provider]] = clients.providers
  def models(provider: ModelRef.Provider): Either[Problems, Vector[ModelRef]] = clients.models(provider)
  def doctor(ref: ModelRef, reach: ModelClients.Reach): Either[Problems, ModelClients.Doctor] =
    clients.doctor(ref, reach)

  def standing: Either[Problems, Vector[Admissions.Standing]] =
    settings.spending.flatMap { spending =>
      admissions.configure(spending.caps)
      admissions.ready.map(_ => admissions.standing(Spend.At.now(clock)))
    }

object ReservingClients:
  trait Settings extends SharedCapability:
    def spending: Either[Problems, Spending]

  object Settings:
    def unconfigured: Settings = new Settings:
      def spending: Either[Problems, Spending] = Left(NonEmptyVector.one(Spending.Problem.Unconfigured))
