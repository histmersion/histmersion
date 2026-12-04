package com.histmersion.server

import com.histmersion.api.settings.instance.Info
import com.histmersion.config.settings.{LayeredSettings, Layers, ReferenceConf}
import com.histmersion.util.database.Schema
import com.histmersion.util.settings.{Access, SettingsFile}
import java.util.concurrent.atomic.AtomicReference

final case class TestComposition(reference: String, trusted: Vector[Access.Network]):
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
      info = Info(Info.Name("Histmersion"), Info.Version("test")),
      schema = Schema.Version("116")
    )
