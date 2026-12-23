package com.histmersion
package operations.grant

import domain.kernel.grant.{Granted, Permission}
import domain.kernel.principal.Principal
import domain.kernel.problem.{Outcome, Problem as KernelProblem}
import kernel.Newtype

import io.github.iltotore.iron.constraint.any.Pure

sealed abstract class Grant[P <: Permission](val name: Grant.Name):
  type Case <: Granted[P]
  private[grant] def minted(principal: Principal): Case

object Grant:
  type Name = Name.T
  object Name extends Newtype[String, Pure]

  enum Problem extends KernelProblem derives CanEqual:
    case NotPermitted(principal: Principal, permission: Name)

    def outcome: Outcome = this match
      case NotPermitted(_, _) => Outcome.Refused

  object InstanceRead extends Grant[Permission.InstanceRead](Name("instance.read")):
    type Case = Granted.InstanceRead
    private[grant] def minted(principal: Principal): Granted.InstanceRead = Granted.InstanceRead(principal)

  object SettingsRead extends Grant[Permission.SettingsRead](Name("settings.read")):
    type Case = Granted.SettingsRead
    private[grant] def minted(principal: Principal): Granted.SettingsRead = Granted.SettingsRead(principal)

  object SettingsWrite extends Grant[Permission.SettingsWrite](Name("settings.write")):
    type Case = Granted.SettingsWrite
    private[grant] def minted(principal: Principal): Granted.SettingsWrite = Granted.SettingsWrite(principal)

  object SettingsAdmin extends Grant[Permission.SettingsAdmin](Name("settings.admin")):
    type Case = Granted.SettingsAdmin
    private[grant] def minted(principal: Principal): Granted.SettingsAdmin = Granted.SettingsAdmin(principal)

  object PersonalRead extends Grant[Permission.PersonalRead](Name("personal.read")):
    type Case = Granted.PersonalRead
    private[grant] def minted(principal: Principal): Granted.PersonalRead = Granted.PersonalRead(principal)

  object PersonalWrite extends Grant[Permission.PersonalWrite](Name("personal.write")):
    type Case = Granted.PersonalWrite
    private[grant] def minted(principal: Principal): Granted.PersonalWrite = Granted.PersonalWrite(principal)

  object LibraryRead extends Grant[Permission.LibraryRead](Name("library.read")):
    type Case = Granted.LibraryRead
    private[grant] def minted(principal: Principal): Granted.LibraryRead = Granted.LibraryRead(principal)

  object LibraryWrite extends Grant[Permission.LibraryWrite](Name("library.write")):
    type Case = Granted.LibraryWrite
    private[grant] def minted(principal: Principal): Granted.LibraryWrite = Granted.LibraryWrite(principal)

  object CatalogueRead extends Grant[Permission.CatalogueRead](Name("catalogue.read")):
    type Case = Granted.CatalogueRead
    private[grant] def minted(principal: Principal): Granted.CatalogueRead = Granted.CatalogueRead(principal)

  object CatalogueWrite extends Grant[Permission.CatalogueWrite](Name("catalogue.write")):
    type Case = Granted.CatalogueWrite
    private[grant] def minted(principal: Principal): Granted.CatalogueWrite = Granted.CatalogueWrite(principal)

  object ResearchRead extends Grant[Permission.ResearchRead](Name("research.read")):
    type Case = Granted.ResearchRead
    private[grant] def minted(principal: Principal): Granted.ResearchRead = Granted.ResearchRead(principal)

  object ResearchWrite extends Grant[Permission.ResearchWrite](Name("research.write")):
    type Case = Granted.ResearchWrite
    private[grant] def minted(principal: Principal): Granted.ResearchWrite = Granted.ResearchWrite(principal)

  def all: Vector[Grant[?]] =
    Vector(
      InstanceRead,
      SettingsRead,
      SettingsWrite,
      SettingsAdmin,
      ResearchRead,
      ResearchWrite,
      PersonalRead,
      PersonalWrite,
      LibraryRead,
      LibraryWrite,
      CatalogueRead,
      CatalogueWrite,
      MediaRead,
      MediaWrite,
      DataBackup,
      LintFix
    )

  object MediaRead extends Grant[Permission.MediaRead](Name("media.read")):
    type Case = Granted.MediaRead
    private[grant] def minted(principal: Principal): Granted.MediaRead = Granted.MediaRead(principal)

  object MediaWrite extends Grant[Permission.MediaWrite](Name("media.write")):
    type Case = Granted.MediaWrite
    private[grant] def minted(principal: Principal): Granted.MediaWrite = Granted.MediaWrite(principal)

  object DataBackup extends Grant[Permission.DataBackup](Name("data.backup")):
    type Case = Granted.DataBackup
    private[grant] def minted(principal: Principal): Granted.DataBackup = Granted.DataBackup(principal)

  object LintFix extends Grant[Permission.LintFix](Name("lint.fix")):
    type Case = Granted.LintFix
    private[grant] def minted(principal: Principal): Granted.LintFix = Granted.LintFix(principal)
