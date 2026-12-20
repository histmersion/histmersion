package com.histmersion
package server

import kernel.boundary.config.NewtypeConfig.given
import util.storage.Root

import hearth.kindlings.sconfigderivation.ConfigReader
import org.ekrich.config.ConfigValueFactory

@main def generateReferencePages(root: String, mode: String): Unit =
  require(mode == "--write" || mode == "--check", "select --write or --check")
  val directory = ConfigReader[Root]
    .from(ConfigValueFactory.fromAnyRef(root))
    .fold(problem => throw IllegalArgumentException(problem.toString), identity)
  ReferencePages.run(directory, mode == "--check")
