package com.histmersion
package domain.automation.managers

import munit.FunSuite

import java.nio.charset.StandardCharsets

final class ManagerVocabularyMigrationSuite extends FunSuite:
  private val migration: String =
    val stream = Option(getClass.getResourceAsStream("/db/migration/V119__automation_manager_vocabularies.sql"))
      .getOrElse(fail("V119 is not on the class path"))
    try String(stream.readAllBytes(), StandardCharsets.UTF_8)
    finally stream.close()

  private val word = "'([a-z-]+)'".r

  private def words(listed: String): Vector[String] = word.findAllMatchIn(listed).map(_.group(1)).toVector

  private val constrained: Map[String, Vector[String]] =
    """(?s)ADD CONSTRAINT (\w+)\s+CHECK \(\w+ = ANY \(ARRAY\[(.*?)\]\)\)""".r
      .findAllMatchIn(migration)
      .map(found => found.group(1) -> words(found.group(2)))
      .toMap

  private val guarded: Map[String, Vector[String]] =
    """(?s)'(\w+\.\w+) ' \|\| quote_literal\(\w+\).*?<> ALL \(ARRAY\[(.*?)\]\)""".r
      .findAllMatchIn(migration)
      .map(found => found.group(1).replace('.', '_').concat("_check") -> words(found.group(2)))
      .toMap

  private val vocabularies: Map[String, Vector[String]] = Map(
    "agent_managers_state_check" -> Manager.State.values.toVector.map(_.wire.toString),
    "manager_items_status_check" -> Manager.Item.Status.values.toVector.map(_.wire.toString),
    "manager_items_origin_check" -> Manager.Item.Origin.values.toVector.map(_.wire.toString),
    "manager_events_kind_check" -> Manager.Event.Kind.values.toVector.map(_.wire.toString)
  )

  test("V119 constrains exactly the four manager vocabularies and its guard checks the same columns"):
    assertEquals(constrained.keySet, vocabularies.keySet)
    assertEquals(guarded.keySet, constrained.keySet)

  test("each CHECK accepts every word its vocabulary writes, in its order, and nothing else"):
    assertEquals(constrained, vocabularies)

  test("the guard refuses exactly the words the CHECK refuses"):
    assertEquals(guarded, constrained)
