package com.histmersion
package server

import api.kernel.operation.{Command, Permission}
import kernel.boundary.text.Show.shown
import operations.registry.OperationReference

import munit.FunSuite

final class ReadOnlyGetSuite extends FunSuite:
  private val reads: Set[Permission.Name] = Set(
    summon[Permission.Named[Permission.InstanceRead]].name,
    summon[Permission.Named[Permission.SettingsRead]].name,
    summon[Permission.Named[Permission.ResearchRead]].name,
    summon[Permission.Named[Permission.PersonalRead]].name,
    summon[Permission.Named[Permission.LibraryRead]].name,
    summon[Permission.Named[Permission.CatalogueRead]].name,
    summon[Permission.Named[Permission.MediaRead]].name
  )

  private lazy val references: Vector[OperationReference] =
    TestLibraryComposition(TestLibraryDefaults.bundled, Vector.empty, TestLibraryDefaults.owner).references

  test("the registry holds GET operations, and every one of them requires a read permission, never a write"):
    val gets = references.filter(_.command.method == Command.Method.Get)
    assert(gets.nonEmpty)
    assertEquals(
      gets
        .filterNot(reference => reads.contains(reference.command.permission))
        .map(reference => s"${reference.id.shown} requires ${reference.command.permission.shown}"),
      Vector.empty
    )
