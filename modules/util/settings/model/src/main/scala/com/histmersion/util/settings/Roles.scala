package com.histmersion.util.settings

import com.histmersion.domain.kernel.problem.{Outcome, Problem as KernelProblem, Problems}
import com.histmersion.kernel.Newtype
import com.histmersion.util.nonempty.NonEmptyVector
import io.github.iltotore.iron.constraint.any.Pure

final case class Roles private (held: Map[Roles.Name, Roles.Holds], trustedAs: Roles.Name):
  def trusted: Roles.Holds = held(trustedAs)
  def anonymous: Roles.Holds = held(Roles.anonymousRole)

object Roles:
  type Name = Name.T
  object Name extends Newtype[String, Pure]

  type Permission = Permission.T
  object Permission extends Newtype[String, Pure]:
    def every: Permission = Permission("*")

  def anonymousRole: Name = Name("anonymous")

  enum Holds derives CanEqual:
    case Every
    case Listed(permissions: Set[Permission])

    def among(candidates: Set[Permission]): Set[Permission] = this match
      case Every               => candidates
      case Listed(permissions) => candidates.intersect(permissions)

  enum Problem extends KernelProblem derives CanEqual:
    case MissingRole(role: Name)
    case UnknownPermission(role: Name, permission: Permission)

    def outcome: Outcome = Outcome.Usage

  def of(
      written: Map[Name, Vector[Permission]],
      trustedAs: Name,
      known: Set[Permission]
  ): Either[Problems, Roles] =
    val missing = Vector(trustedAs, anonymousRole).distinct.filterNot(written.contains).map(Problem.MissingRole(_))
    val unknown = written.toVector.sortBy(_._1).flatMap { (role: Name, permissions: Vector[Permission]) =>
      permissions.filterNot(permission => permission == Permission.every || known.contains(permission)).map {
        permission => Problem.UnknownPermission(role, permission)
      }
    }
    NonEmptyVector
      .from(missing ++ unknown)
      .toLeft(
        Roles(
          held = written.map((role: Name, permissions: Vector[Permission]) =>
            role -> (if permissions.contains(Permission.every) then Holds.Every else Holds.Listed(permissions.toSet))
          ),
          trustedAs = trustedAs
        )
      )
