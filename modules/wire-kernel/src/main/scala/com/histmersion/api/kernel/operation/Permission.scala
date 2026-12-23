package com.histmersion
package api.kernel.operation

import kernel.Newtype

import io.github.iltotore.iron.constraint.any.Pure

sealed trait Permission

object Permission:
  sealed trait InstanceRead extends Permission
  sealed trait SettingsRead extends Permission
  sealed trait SettingsWrite extends Permission
  sealed trait SettingsAdmin extends Permission
  sealed trait ResearchRead extends Permission
  sealed trait ResearchWrite extends Permission
  sealed trait PersonalRead extends Permission
  sealed trait PersonalWrite extends Permission
  sealed trait LibraryRead extends Permission
  sealed trait LibraryWrite extends Permission
  sealed trait CatalogueRead extends Permission
  sealed trait CatalogueWrite extends Permission
  sealed trait MediaRead extends Permission
  sealed trait MediaWrite extends Permission
  sealed trait DataBackup extends Permission
  sealed trait LintFix extends Permission

  type Name = Name.T
  object Name extends Newtype[String, Pure]

  final case class Named[P <: Permission](name: Name)

  object Named:
    given instanceRead: Named[InstanceRead] = Named(Name("instance.read"))
    given settingsRead: Named[SettingsRead] = Named(Name("settings.read"))
    given settingsWrite: Named[SettingsWrite] = Named(Name("settings.write"))
    given settingsAdmin: Named[SettingsAdmin] = Named(Name("settings.admin"))
    given researchRead: Named[ResearchRead] = Named(Name("research.read"))
    given researchWrite: Named[ResearchWrite] = Named(Name("research.write"))
    given personalRead: Named[PersonalRead] = Named(Name("personal.read"))
    given personalWrite: Named[PersonalWrite] = Named(Name("personal.write"))
    given libraryRead: Named[LibraryRead] = Named(Name("library.read"))
    given libraryWrite: Named[LibraryWrite] = Named(Name("library.write"))
    given catalogueRead: Named[CatalogueRead] = Named(Name("catalogue.read"))
    given catalogueWrite: Named[CatalogueWrite] = Named(Name("catalogue.write"))
    given mediaRead: Named[MediaRead] = Named(Name("media.read"))
    given mediaWrite: Named[MediaWrite] = Named(Name("media.write"))
    given dataBackup: Named[DataBackup] = Named(Name("data.backup"))
    given lintFix: Named[LintFix] = Named(Name("lint.fix"))

    def all: Vector[Name] =
      Vector(
        instanceRead,
        settingsRead,
        settingsWrite,
        settingsAdmin,
        researchRead,
        researchWrite,
        personalRead,
        personalWrite,
        libraryRead,
        libraryWrite,
        catalogueRead,
        catalogueWrite,
        mediaRead,
        mediaWrite,
        dataBackup,
        lintFix
      ).map(_.name)
