package com.histmersion.server

import com.histmersion.api.settings.instance.Info
import com.histmersion.config.settings.{LayeredSettings, Layers, ReferenceConf}
import com.histmersion.util.database.Schema
import com.histmersion.util.settings.{Access, Roles, SettingsFile}
import java.util.concurrent.atomic.AtomicReference

final case class TestComposition(reference: String, trusted: Vector[Access.Network], trustedAs: Roles.Name):
  def composition: Composition =
    val layers = Layers
      .of(reference, Layers.UserFile.none, Map.empty)
      .fold(problem => throw AssertionError(problem.toString), identity)
    Composition(
      settings = LayeredSettings(
        layers,
        ReferenceConf.of(reference).catalogue,
        SettingsFile.InMemory(AtomicReference(None))
      ),
      access = Access(
        trusted = trusted,
        authenticated = Vector.empty,
        refused = Vector.empty,
        hosts = Vector.empty,
        origins = Vector.empty,
        key = None
      ),
      roles = Roles
        .of(TestComposition.roles, trustedAs, ServerPolicy.known)
        .fold(problems => throw AssertionError(problems.toString), identity),
      info = Info(Info.Name("Histmersion"), Info.Version("test")),
      schema = Schema.Version("116")
    )

object TestComposition:
  def owner: Roles.Name = Roles.Name("owner")
  def reader: Roles.Name = Roles.Name("reader")

  def roles: Map[Roles.Name, Vector[Roles.Permission]] = Map(
    owner -> Vector(Roles.Permission.every),
    reader -> Vector(Roles.Permission("instance.read"), Roles.Permission("settings.read")),
    Roles.anonymousRole -> Vector(Roles.Permission("instance.read"))
  )
