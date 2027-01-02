package com.histmersion
package server

import kernel.boundary.config.NewtypeConfig.given
import kernel.boundary.text.Show.shown
import util.storage.Root

import hearth.kindlings.sconfigderivation.ConfigReader
import org.ekrich.config.ConfigValueFactory

@main def generateWireSamples(root: String, mode: String): Unit =
  require(mode == "--write" || mode == "--check", "select --write or --check")
  val directory = ConfigReader[Root]
    .from(ConfigValueFactory.fromAnyRef(root))
    .fold(problem => throw IllegalArgumentException(problem.toString), identity)
  val found = WireSampleFiles.run(directory, write = mode == "--write")
  require(
    found.stale.isEmpty && found.extra.isEmpty,
    s"STALE wire samples: ${(found.stale ++ found.extra).map(_.shown).mkString(", ")}; run HISTMERSION_UPDATE_WIRE_SAMPLES=1 tools/gen-wire-samples.sh"
  )
