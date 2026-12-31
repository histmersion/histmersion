package com.histmersion
package server.data

import domain.automation.data.AutomationProtocol
import domain.catalogue.data.CatalogueProtocol
import domain.library.data.LibraryProtocol
import domain.media.data.MediaProtocol
import domain.personal.data.PersonalProtocol
import domain.research.data.ResearchData
import util.data.registry.{Contribution, DataProtocol, Registry}

object Contributions:
  def all: Vector[Contribution] = Vector(
    AutomationProtocol.contribution,
    CatalogueProtocol.contribution,
    MediaProtocol.contribution,
    LibraryProtocol.contribution,
    ResearchData.contribution,
    PersonalProtocol.contribution,
    DataProtocol.contribution,
    JobsProtocol.contribution,
    IdentityProtocol.contribution,
    LogProtocol.contribution,
    DatabaseProtocol.contribution
  )

  def registry: Either[Registry.Conflict, Registry] = Registry.from(all)

  def registered: Registry = registry.fold(conflict => throw IllegalStateException(conflict.toString), identity)
