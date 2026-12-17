package com.histmersion
package util.data.diagnostics

import domain.kernel.grant.Granted
import domain.kernel.problem.{Outcome, Problem as KernelProblem, Problems}
import kernel.Newtype
import util.data.registry.{Contribution, Registry}
import util.database.{PhysicalStats, Schema}
import util.nonempty.NonEmptyVector

import io.github.iltotore.iron.constraint.any.Pure

import java.util.concurrent.atomic.AtomicReference

trait DiagnosticsService:
  def figures()(using Granted.SettingsRead): Either[Problems, Vector[Figure]]
  def database()(using Granted.SettingsRead): Either[Problems, PhysicalStats.Database]
  def largest(limit: DiagnosticsService.Limit)(using
      Granted.SettingsRead
  ): Either[Problems, Vector[PhysicalStats.Table]]
  def owned()(using Granted.SettingsRead): Either[Problems, Vector[DiagnosticsService.Owned]]

object DiagnosticsService:
  type Limit = Limit.T
  object Limit extends Newtype[Int, Pure]:
    def first[A](values: Vector[A], limit: Limit): Vector[A] = values.take(unwrap(limit).max(0))

  final case class Owned(owner: Contribution.Owner, bytes: Schema.Bytes) derives CanEqual

  final case class Physical(database: Option[PhysicalStats.Database], tables: Vector[PhysicalStats.Table])
      derives CanEqual

  object Physical:
    def unmeasured: Physical = Physical(None, Vector.empty)

  enum Problem extends KernelProblem derives CanEqual:
    case Unregistered(owner: Contribution.Owner)
    case Undeclared(owner: Contribution.Owner)
    case Duplicate(owner: Contribution.Owner)
    case Unserved(owner: Contribution.Owner)
    case Mismatch(owner: Contribution.Owner, declared: Vector[Figure.Noun], counted: Vector[Figure.Noun])
    case Unmeasured

    def outcome: Outcome = this match
      case Unregistered(_)   => Outcome.Fault
      case Undeclared(_)     => Outcome.Fault
      case Duplicate(_)      => Outcome.Fault
      case Unserved(_)       => Outcome.Fault
      case Mismatch(_, _, _) => Outcome.Fault
      case Unmeasured        => Outcome.Unavailable

  final private case class Declared(owner: Contribution.Owner, nouns: Vector[Figure.Noun]) derives CanEqual

  final private case class Plan(declared: Vector[Declared], registered: Vector[(Contribution.Owner, Schema.Table)])

  def apply(registry: Registry, owners: Vector[Figures], stats: PhysicalStats): Either[Problems, DiagnosticsService] =
    planned(registry, owners).map(plan => Implementation(plan, owners, stats))

  def memory(
      registry: Registry,
      owners: Vector[Figures],
      state: AtomicReference[Physical]
  ): Either[Problems, InMemory] =
    planned(registry, owners).map(plan => InMemory(plan, owners, state))

  private def planned(registry: Registry, owners: Vector[Figures]): Either[Problems, Plan] =
    val declared = registry.contributions
      .filter(contribution => contribution.figuresScope == Figure.Scope.Corpus && contribution.figures.nonEmpty)
      .map(contribution => Declared(contribution.owner, contribution.figures))
    val serving = owners.map(_.owner)
    val problems =
      serving.filterNot(registry.owners.contains).map(Problem.Unregistered(_)) ++
        serving
          .filter(registry.owners.contains)
          .filterNot(owner => declared.exists(_.owner == owner))
          .map(
            Problem.Undeclared(_)
          ) ++
        serving.diff(serving.distinct).distinct.map(Problem.Duplicate(_)) ++
        declared.map(_.owner).filterNot(serving.contains).map(Problem.Unserved(_))
    NonEmptyVector
      .from(problems)
      .toLeft(Plan(declared, registry.tables.map((owner, table) => owner -> table.name)))

  final private class Implementation(plan: Plan, owners: Vector[Figures], stats: PhysicalStats)
      extends DiagnosticsService:
    def figures()(using Granted.SettingsRead): Either[Problems, Vector[Figure]] = counted(plan, owners)
    def database()(using Granted.SettingsRead): Either[Problems, PhysicalStats.Database] = stats.database
    def largest(limit: Limit)(using Granted.SettingsRead): Either[Problems, Vector[PhysicalStats.Table]] =
      stats.tables.map(tables => listed(plan, tables, limit))
    def owned()(using Granted.SettingsRead): Either[Problems, Vector[Owned]] =
      stats.tables.map(tables => summed(plan, tables))

  final class InMemory private[DiagnosticsService] (
      plan: Plan,
      owners: Vector[Figures],
      state: AtomicReference[Physical]
  ) extends DiagnosticsService:
    def figures()(using Granted.SettingsRead): Either[Problems, Vector[Figure]] = counted(plan, owners)
    def database()(using Granted.SettingsRead): Either[Problems, PhysicalStats.Database] =
      state.get().database.toRight(NonEmptyVector.one(Problem.Unmeasured))
    def largest(limit: Limit)(using Granted.SettingsRead): Either[Problems, Vector[PhysicalStats.Table]] =
      Right(listed(plan, PhysicalStats.largestFirst(state.get().tables), limit))
    def owned()(using Granted.SettingsRead): Either[Problems, Vector[Owned]] =
      Right(summed(plan, state.get().tables))

  private def counted(plan: Plan, owners: Vector[Figures]): Either[Problems, Vector[Figure]] =
    owners
      .foldLeft[Either[Problems, Vector[(Contribution.Owner, Vector[Figure])]]](Right(Vector.empty)) { (done, port) =>
        done.flatMap(found => port.counted().map(figures => found :+ (port.owner -> figures)))
      }
      .flatMap { found =>
        plan.declared.foldLeft[Either[Problems, Vector[Figure]]](Right(Vector.empty)) { (done, declared) =>
          done.flatMap { figures =>
            val mine = found.filter(_._1 == declared.owner).flatMap(_._2)
            if mine.map(_.noun) == declared.nouns then Right(figures ++ mine)
            else
              Left(
                NonEmptyVector
                  .one(Problem.Mismatch(owner = declared.owner, declared = declared.nouns, counted = mine.map(_.noun)))
              )
          }
        }
      }

  private def registered(plan: Plan, tables: Vector[PhysicalStats.Table]): Vector[PhysicalStats.Table] =
    val names = plan.registered.map(_._2).toSet
    tables.filter(table => names.contains(table.name))

  private def listed(plan: Plan, tables: Vector[PhysicalStats.Table], limit: Limit): Vector[PhysicalStats.Table] =
    Limit.first(registered(plan, tables), limit)

  private def summed(plan: Plan, tables: Vector[PhysicalStats.Table]): Vector[Owned] =
    plan.registered
      .map(_._1)
      .distinct
      .map { owner =>
        val mine = plan.registered.filter(_._1 == owner).map(_._2).toSet
        Owned(owner, Schema.Bytes.total(tables.filter(table => mine.contains(table.name)).map(_.bytes)))
      }
