package com.histmersion.server

import com.github.plokhotnyuk.jsoniter_scala.core.{readFromString, writeToString}
import hearth.kindlings.jsoniterjson.Json
import hearth.kindlings.jsoniterjson.codec.JsonCodec
import hearth.kindlings.tapiropenapijsoniter.OpenApiJsoniter
import munit.FunSuite
import sttp.tapir.docs.openapi.{OpenAPIDocsInterpreter, OpenAPIDocsOptions}

final class OpenApiContractSuite extends FunSuite:
  import OpenApiContractSuite.*

  private val reference = "histmersion { server { port = 8000 } }"

  private def document: Json =
    val endpoints = TestComposition(reference, Vector.empty).composition.endpoints.map(_.endpoint).toList
    val openApi = OpenAPIDocsInterpreter(OpenAPIDocsOptions.default.copy(markOptionsAsNullable = true))
      .toOpenAPI(endpoints, "Histmersion", "contract")
    readFromString(writeToString(openApi)(using OpenApiJsoniter.openapi_3_1.openAPICodec))(using
      JsonCodec.jsonValueCodec
    )

  private def master: Json =
    val stream = getClass.getResourceAsStream("/contract/master-4bbd94b98/openapi.json")
    try readFromString(String(stream.readAllBytes(), "UTF-8"))(using JsonCodec.jsonValueCodec)
    finally stream.close()

  test("the instance and settings operations differ from master's only where listed"):
    val found = OpenApiComparison(master = master, next = document).differences(compared)
    assertEquals(found.sorted, (intended ++ notYet).sorted)

  test("the wire Error's outcome replaces master's code, as migration.md §6 records"):
    val found = OpenApiComparison(master = master, next = document).differences(compared)
    assertEquals(found.filter(_.startsWith("schema Error")).filterNot(notYet.contains), errorOutcome)

object OpenApiContractSuite:
  def compared: Vector[String] = Vector("/api/version", "/api/health", "/api/settings", "/api/session")

  def intended: Vector[String] = errorOutcome ++ session ++ statedFields ++ enumerations

  def notYet: Vector[String] = settingsWrite ++ pageHeader ++ problemData ++ nonEmptyProblems ++ decodeFailures

  def errorOutcome: Vector[String] = Vector(
    "schema Error.required: only next lists outcome",
    """schema Error.properties: only master has code = {"type":["string","null"]}""",
    """schema Error.properties: only next has outcome = {"$ref":"#/components/schemas/Outcome"}"""
  )

  def session: Vector[String] = Vector("/api/session: only next serves it")

  def statedFields: Vector[String] = Vector(
    "schema Health.required: only next lists warnings",
    """schema Page1 (next: Page): only next has required = ["sections"]""",
    "schema Section.required: only next lists doc, fields",
    "schema Field.required: only next lists doc, source"
  )

  def enumerations: Vector[String] = Vector(
    """schema Health.properties.status: master states {"type":"string"}, next refers to Status""",
    """schema Health.properties.db: master states {"type":"string"}, next refers to Database""",
    """schema Field.properties.kind: master states {"type":"string"}, next refers to Kind""",
    """schema Field.properties.source: master states {"type":"string"}, next refers to Source""",
    """schema Credential.properties.rule: master states {"type":"string"}, next refers to Rule""",
    """schema Credential.properties.form: master states {"type":"string"}, next refers to Form"""
  )

  def settingsWrite: Vector[String] = Vector(
    "/api/settings: only master has post = " +
      """{"operationId":"postApiSettings","requestBody":{"content":{"application/json":{"schema":""" +
      """{"$ref":"#/components/schemas/Write"}}},"required":true},"responses":{"200":{"description":"",""" +
      """"content":{"application/json":{"schema":{"$ref":"#/components/schemas/Written"}}}},"400":""" +
      """{"description":"Invalid value for: body","content":{"application/json":{"schema":""" +
      """{"$ref":"#/components/schemas/Error"}}}},"default":{"description":"","content":""" +
      """{"application/json":{"schema":{"$ref":"#/components/schemas/Error"}}}}}}"""
  )

  def pageHeader: Vector[String] =
    Vector(
      """file = {"type":["string","null"]}""",
      """exists = {"type":"boolean"}""",
      """version = {"type":"string"}""",
      """problems = {"type":"array","items":{"type":"string"}}""",
      """restartable = {"type":"boolean"}""",
      """setupDue = {"type":"boolean"}"""
    ).map(property => s"schema Page1 (next: Page).properties: only master has $property")

  def problemData: Vector[String] = Vector(
    "schema Problem.required: only master lists data",
    "schema Problem.properties: only master has data = {}"
  )

  def nonEmptyProblems: Vector[String] = Vector("schema Error.properties.problems: only master has minItems = 1")

  def decodeFailures: Vector[String] =
    Vector("/api/version.get", "/api/health.get", "/api/settings.get").map(operation =>
      s"""$operation.responses: only next has 400 = """ +
        """{"description":"Invalid value","content":{"text/plain":{"schema":{"type":"string"}}}}"""
    )
