package com.histmersion
package server

import api.automation.approvals.Approval
import domain.kernel.problem.Problem
import kernel.Newtype
import kernel.boundary.text.Show.shown
import operations.registry.ToolInput
import util.storage.{Content, Files, Key, Location, Root}

import hearth.kindlings.tapirschemaderivation.KindlingsSchema
import io.github.iltotore.iron.constraint.any.Pure

@main def recordApprovalContracts(directory: String): Unit =
  object Destination extends Newtype[String, Pure]:
    def rooted(text: String): Root = Root.lift.carried(carry(text))
  val files = Files
    .existing(Location.Recordings, Destination.rooted(directory))
    .fold(problems => throw Problem.Raised(problems), identity)
  val schemas = Vector(
    Key("approval-query-schema.json") -> ToolInput.of(summon[KindlingsSchema[Approval.Query]].schema),
    Key("approval-bulk-schema.json") -> ToolInput.of(summon[KindlingsSchema[Approval.Bulk]].schema),
    Key("approval-page-schema.json") -> ToolInput.of(summon[KindlingsSchema[Approval.Page]].schema)
  )
  schemas.foreach { (key, schema) =>
    files.write(key, Content.utf8(schema.shown + "\n")).fold(problems => throw Problem.Raised(problems), identity)
  }
