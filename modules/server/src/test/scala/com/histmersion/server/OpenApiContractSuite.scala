package com.histmersion.server

import com.github.plokhotnyuk.jsoniter_scala.core.{readFromString, writeToString}
import com.histmersion.api.kernel.operation.Operation
import com.histmersion.api.kernel.problem.Error
import hearth.kindlings.jsoniterjson.Json
import hearth.kindlings.jsoniterjson.codec.JsonCodec
import hearth.kindlings.tapiropenapijsoniter.OpenApiJsoniter
import munit.FunSuite
import sttp.model.StatusCode
import sttp.tapir.docs.openapi.{OpenAPIDocsInterpreter, OpenAPIDocsOptions}
import sttp.tapir.internal.RichEndpointOutput
import sttp.tapir.{statusCode, EndpointIO, EndpointOutput}

final class OpenApiContractSuite extends FunSuite:
  import OpenApiContractSuite.*

  private val reference = "histmersion { server { port = 8000 } }"

  private def document: Json =
    val endpoints = TestComposition(reference, Vector.empty).composition.documented.toList
    val options = OpenAPIDocsOptions.default.copy(
      markOptionsAsNullable = true,
      defaultDecodeFailureOutput = input => OpenAPIDocsOptions.defaultDecodeFailureOutput(input).map(usage)
    )
    val openApi = OpenAPIDocsInterpreter(options).toOpenAPI(endpoints, "Histmersion", "contract")
    readFromString(writeToString(openApi)(using OpenApiJsoniter.openapi_3_1.openAPICodec))(using
      JsonCodec.jsonValueCodec
    )

  private def master: Json =
    val stream = getClass.getResourceAsStream("/contract/master-4bbd94b98/openapi.json")
    try readFromString(String(stream.readAllBytes(), "UTF-8"))(using JsonCodec.jsonValueCodec)
    finally stream.close()

  test("the instance, settings, bookmark and note operations differ from master's only where listed"):
    val found = OpenApiComparison(master = master, next = document).differences(compared)
    assertEquals(found.sorted, (intended ++ notYet).sorted)

  test("the wire Error's outcome replaces master's code, as migration.md §6 records"):
    val found = OpenApiComparison(master = master, next = document).differences(compared)
    assertEquals(found.filter(_.startsWith("schema Error")).filterNot(notYet.contains), errorOutcome)

object OpenApiContractSuite:
  private def usage(text: EndpointOutput[?]): EndpointOutput[?] =
    val description = text.traverseOutputs { case body: EndpointIO.Body[?, ?] => body.info.description.toVector }
    statusCode(StatusCode.BadRequest).and(Operation.json[Error].description(description.mkString(", ")))

  def compared: Vector[String] =
    Vector(
      "/api/version",
      "/api/health",
      "/api/settings",
      "/api/session",
      "/api/bookmarks",
      "/api/bookmarks/{id}",
      "/api/notes",
      "/api/notes/{id}"
    )

  def intended: Vector[String] = errorOutcome ++ session ++ statedFields ++ enumerations ++ bookmarks ++ notes

  private def noteById(method: String): Vector[String] =
    Vector(
      s"/api/notes/{id}.$method.parameters[0].schema: only next has format = uuid",
      s"""/api/notes/{id}.$method.responses: only next has 400 = {"description":"Invalid value for: path """ +
        """parameter id","content":{"application/json":{"schema":{"$ref":"#/components/schemas/Error"}}}}"""
    )

  def notes: Vector[String] = noteById("get") ++ noteById("delete") ++ Vector(
    """/api/notes.get.parameters[0].schema: only master has type = ["string","null"]""",
    """/api/notes.get.parameters[0].schema: only next has anyOf = [{"$ref":"#/components/schemas/Kind1"},""" +
      """{"type":"null"}]""",
    "/api/notes.get.responses.400.description: master Invalid value for: query parameter limit, " +
      "next Invalid value for: query parameter kind, Invalid value for: query parameter limit",
    "/api/notes/{id}.patch.parameters[0].schema: only next has format = uuid",
    "/api/notes/{id}.patch.responses.400.description: master Invalid value for: body, " +
      "next Invalid value for: path parameter id, Invalid value for: body",
    "schema Edit1.properties.ifUpdatedAt: only next has format = date-time",
    "schema Note.properties.createdAt: only next has format = date-time",
    "schema Note.properties.id: only next has format = uuid",
    "schema Note.properties.updatedAt: only next has format = date-time",
    "schema Note.required: only next lists createdAt, updatedAt"
  )

  def bookmarks: Vector[String] = Vector(
    """/api/bookmarks.get.parameters[0].schema: only master has type = ["string","null"]""",
    """/api/bookmarks.get.parameters[0].schema: only next has anyOf = [{"$ref":"#/components/schemas/Kind1"},""" +
      """{"type":"null"}]""",
    "/api/bookmarks.get.responses.400.description: master Invalid value for: query parameter limit, " +
      "next Invalid value for: query parameter kind, Invalid value for: query parameter limit",
    "/api/bookmarks/{id}.delete.parameters[0].schema: only next has format = uuid",
    """/api/bookmarks/{id}.delete.responses: only next has 400 = {"description":"Invalid value for: path """ +
      """parameter id","content":{"application/json":{"schema":{"$ref":"#/components/schemas/Error"}}}}""",
    "/api/bookmarks/{id}.patch.parameters[0].schema: only next has format = uuid",
    "/api/bookmarks/{id}.patch.responses.400.description: master Invalid value for: body, " +
      "next Invalid value for: path parameter id, Invalid value for: body",
    "schema Bookmark.properties.createdAt: only next has format = date-time",
    "schema Bookmark.properties.id: only next has format = uuid",
    "schema Bookmark.properties.updatedAt: only next has format = date-time",
    "schema Bookmark.required: only next lists createdAt, updatedAt",
    """schema Target.properties.kind: master states {"type":"string","enum":["source","article","event",""" +
      """"place","picture","goal","view","point","period"]}, next refers to Kind1"""
  )

  def notYet: Vector[String] = problemData ++ nonEmptyProblems

  def errorOutcome: Vector[String] = Vector(
    "schema Error.required: only next lists outcome",
    """schema Error.properties: only master has code = {"type":["string","null"]}""",
    """schema Error.properties: only next has outcome = {"$ref":"#/components/schemas/Outcome"}"""
  )

  def session: Vector[String] = Vector("/api/session: only next serves it")

  def statedFields: Vector[String] = Vector(
    "schema Health.required: only next lists warnings",
    "schema Page1 (next: Page): only next has required = " +
      """["exists","version","sections","problems","restartable","setupDue"]""",
    "schema Section.required: only next lists doc, fields",
    "schema Field.required: only next lists doc, source",
    "schema Write.required: only next lists literalConsent, reload",
    "schema Written.required: only next lists changed, unchanged, version, created, restart, warnings, restartable",
    "schema ReloadReport.required: only next lists applied, restartOnly, rebuilt, plugins, draining, errors, warnings"
  )

  def enumerations: Vector[String] = Vector(
    """schema Health.properties.status: master states {"type":"string"}, next refers to Status""",
    """schema Health.properties.db: master states {"type":"string"}, next refers to Database""",
    """schema Field.properties.kind: master states {"type":"string"}, next refers to Kind""",
    """schema Field.properties.source: master states {"type":"string"}, next refers to Source""",
    """schema Credential.properties.rule: master states {"type":"string"}, next refers to Rule""",
    """schema Credential.properties.form: master states {"type":"string"}, next refers to Form"""
  )

  def problemData: Vector[String] = Vector(
    "schema Problem.required: only master lists data",
    "schema Problem.properties: only master has data = {}"
  )

  def nonEmptyProblems: Vector[String] = Vector("schema Error.properties.problems: only master has minItems = 1")
