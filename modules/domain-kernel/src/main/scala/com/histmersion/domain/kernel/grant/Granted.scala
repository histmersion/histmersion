package com.histmersion
package domain.kernel.grant

import domain.kernel.capability.Authority
import domain.kernel.principal.Principal

import hearth.MacroCommonsScala3

import scala.annotation.publicInBinary
import scala.language.adhocExtensions
import scala.quoted.{Expr as Quoted, Quotes}

sealed trait Granted[+P <: Permission] extends Authority:
  def principal: Principal

object Granted:
  final class InstanceRead @publicInBinary private[grant] (val principal: Principal)
      extends Granted[Permission.InstanceRead]

  object InstanceRead:
    inline def apply(principal: Principal): InstanceRead =
      Minting.atOperations()
      new InstanceRead(principal)

  final class SettingsRead @publicInBinary private[grant] (val principal: Principal)
      extends Granted[Permission.SettingsRead]

  object SettingsRead:
    inline def apply(principal: Principal): SettingsRead =
      Minting.atOperations()
      new SettingsRead(principal)

  final class SettingsWrite @publicInBinary private[grant] (val principal: Principal)
      extends Granted[Permission.SettingsWrite]

  object SettingsWrite:
    inline def apply(principal: Principal): SettingsWrite =
      Minting.atOperations()
      new SettingsWrite(principal)

  final class SettingsAdmin @publicInBinary private[grant] (val principal: Principal)
      extends Granted[Permission.SettingsAdmin]

  object SettingsAdmin:
    inline def apply(principal: Principal): SettingsAdmin =
      Minting.atOperations()
      new SettingsAdmin(principal)

  final class PersonalRead @publicInBinary private[grant] (val principal: Principal)
      extends Granted[Permission.PersonalRead]

  object PersonalRead:
    inline def apply(principal: Principal): PersonalRead =
      Minting.atOperations()
      new PersonalRead(principal)

  final class PersonalWrite @publicInBinary private[grant] (val principal: Principal)
      extends Granted[Permission.PersonalWrite]

  object PersonalWrite:
    inline def apply(principal: Principal): PersonalWrite =
      Minting.atOperations()
      new PersonalWrite(principal)

  final class CatalogueRead @publicInBinary private[grant] (val principal: Principal)
      extends Granted[Permission.CatalogueRead]

  object CatalogueRead:
    inline def apply(principal: Principal): CatalogueRead =
      Minting.atOperations()
      new CatalogueRead(principal)

  final class CatalogueWrite @publicInBinary private[grant] (val principal: Principal)
      extends Granted[Permission.CatalogueWrite]

  object CatalogueWrite:
    inline def apply(principal: Principal): CatalogueWrite =
      Minting.atOperations()
      new CatalogueWrite(principal)

  final class LibraryRead @publicInBinary private[grant] (val principal: Principal)
      extends Granted[Permission.LibraryRead]

  object LibraryRead:
    inline def apply(principal: Principal): LibraryRead =
      Minting.atOperations()
      new LibraryRead(principal)

  final class LibraryWrite @publicInBinary private[grant] (val principal: Principal)
      extends Granted[Permission.LibraryWrite]

  object LibraryWrite:
    inline def apply(principal: Principal): LibraryWrite =
      Minting.atOperations()
      new LibraryWrite(principal)
  final class ResearchRead @publicInBinary private[grant] (val principal: Principal)
      extends Granted[Permission.ResearchRead]

  object ResearchRead:
    inline def apply(principal: Principal): ResearchRead =
      Minting.atOperations()
      new ResearchRead(principal)

  final class ResearchWrite @publicInBinary private[grant] (val principal: Principal)
      extends Granted[Permission.ResearchWrite]

  object ResearchWrite:
    inline def apply(principal: Principal): ResearchWrite =
      Minting.atOperations()
      new ResearchWrite(principal)

  final class MediaRead @publicInBinary private[grant] (val principal: Principal) extends Granted[Permission.MediaRead]

  object MediaRead:
    inline def apply(principal: Principal): MediaRead =
      Minting.atOperations()
      new MediaRead(principal)

  final class MediaWrite @publicInBinary private[grant] (val principal: Principal)
      extends Granted[Permission.MediaWrite]

  object MediaWrite:
    inline def apply(principal: Principal): MediaWrite =
      Minting.atOperations()
      new MediaWrite(principal)

  final class DataBackup @publicInBinary private[grant] (val principal: Principal)
      extends Granted[Permission.DataBackup]

  object DataBackup:
    inline def apply(principal: Principal): DataBackup =
      Minting.atOperations()
      new DataBackup(principal)

  final class LintFix @publicInBinary private[grant] (val principal: Principal) extends Granted[Permission.LintFix]

  object LintFix:
    inline def apply(principal: Principal): LintFix =
      Minting.atOperations()
      new LintFix(principal)

  type LibraryRepair = Granted[Permission.LibraryWrite | Permission.LintFix]
  type ResearchRepair = Granted[Permission.ResearchWrite | Permission.LintFix]

  final class Minting(q: Quotes) extends MacroCommonsScala3(using q):
    private val operations = "com.histmersion.operations"

    private def enclosingPackage: Option[String] =
      Iterator
        .iterate(q.reflect.Symbol.spliceOwner)(_.owner)
        .takeWhile(owner => !owner.isNoSymbol)
        .find(_.isPackageDef)
        .map(_.fullName)

    private def inOperations(packageName: String): Boolean =
      packageName.equals(operations) || packageName.startsWith(s"$operations.")

    private def inTestSources: Boolean =
      val path = q.reflect.Position.ofMacroExpansion.sourceFile.path.replace('\\', '/')
      path.contains("/src/test/") && !path.contains("/src/main/")

    def checkedSite: Expr[Unit] =
      val site = enclosingPackage
      if site.exists(inOperations) || inTestSources then Expr(())
      else
        Environment.reportErrorAndAbort(
          s"Granted is minted only by the operations registry (rewrite/design/features.md §5), not in " +
            site.fold("the empty package")(packageName => packageName) +
            ": take the Granted your caller lends (a `using` parameter) instead"
        )

  object Minting:
    inline def atOperations(): Unit = ${ checkedSiteExpansion }

    def checkedSiteExpansion(using q: Quotes): Quoted[Unit] = Minting(q).checkedSite
