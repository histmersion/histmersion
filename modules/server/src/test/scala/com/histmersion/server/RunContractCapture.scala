package com.histmersion
package server

import api.automation.agents.RunInfo
import domain.kernel.problem.Problem
import kernel.Newtype
import kernel.boundary.text.Show.shown
import operations.registry.ToolInput
import util.storage.{Content, Files, Key, Location, Root}

import hearth.kindlings.tapirschemaderivation.KindlingsSchema
import io.github.iltotore.iron.constraint.any.Pure

@main def recordRunListContract(directory: String): Unit =
  object Destination extends Newtype[String, Pure]:
    def rooted(text: String): Root = Root.lift.carried(carry(text))
  val schema = ToolInput.of(summon[KindlingsSchema[RunInfo.ListQuery]].schema).shown
  val files = Files
    .existing(Location.Recordings, Destination.rooted(directory))
    .fold(problems => throw Problem.Raised(problems), identity)
  files
    .write(Key("run-list-schema.json"), Content.utf8(schema + "\n"))
    .fold(problems => throw Problem.Raised(problems), identity)
