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
    val endpoints = TestComposition(reference, Vector.empty, TestComposition.owner).composition.documented.toList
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

  test("the instance, settings, personal and periods operations differ from master's only where listed"):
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
      "/api/about",
      "/api/config",
      "/api/config/reload",
      "/api/server/restart",
      "/api/bookmarks",
      "/api/bookmarks/{id}",
      "/api/notes",
      "/api/notes/{id}",
      "/api/periods",
      "/api/periods/{id}",
      "/api/periods/seed",
      "/api/periods/import",
      "/api/periods/fetch"
    )

  def intended: Vector[String] =
    errorOutcome ++ session ++ statedFields ++ enumerations ++ titles ++ bookmarks ++ notes ++ periods

  def periods: Vector[String] = Vector(
    """/api/periods.get.parameters[0]: only next has description = label substring, case-insensitive, e.g. Minoan""",
    """/api/periods.get.parameters[1]: only next has description = exact region, case-insensitive, e.g. Crete""",
    """/api/periods.get.parameters[2]: only next has description = signed year the period must reach (BCE negative)""",
    """/api/periods.get.parameters[3]: only next has description = signed year the period must start by""",
    """/api/periods/fetch.post.parameters[0]: only next has description = the source to fetch: periodo""",
    """/api/periods/fetch.post.parameters[1]: only next has description = a PeriodO authority id, e.g. p0ds9qj (repeatable; default: the configured collections)""",
    """/api/periods/import.post.parameters[0]: only next has description = keep only this PeriodO authority id (repeatable)""",
    """/api/periods/import.post.parameters[1].schema: only master has type = ["string","null"]""",
    """/api/periods/import.post.parameters[1].schema: only next has anyOf = [{"$ref":"#/components/schemas/Dataset"},{"type":"null"}]""",
    """/api/periods/import.post.parameters[1]: only next has description = seed or local (default local)""",
    """/api/periods/import.post.responses: only next has 400 = {"description":"Invalid value for: query parameter dataset","content":{"application/json":{"schema":{"$ref":"#/components/schemas/Error"}}}}""",
    """/api/periods/seed.post.parameters[0].schema: only master has default = false""",
    """/api/periods/seed.post.parameters[0].schema: only master has type = boolean""",
    """/api/periods/seed.post.parameters[0].schema: only next has anyOf = [{"$ref":"#/components/schemas/Replace"},{"type":"null"}]""",
    """/api/periods/seed.post.parameters[0]: only next has description = also delete the seed periods the bundled seed no longer has""",
    """schema Detail1 (next: Detail).required: only next lists children""",
    """schema HistoricalPeriod.properties.preset: only master has enum = ["aegean","anatolia","britain-ireland","central-asia","central-europe","china","cyprus","eastern-europe","egypt","iberia","iran","italy","levant-mesopotamia","scandinavia","south-asia","southeast-europe","broad"]""",
    """schema HistoricalPeriod.properties.preset: only master has type = ["string","null"]""",
    """schema HistoricalPeriod.properties.preset: only next has anyOf = [{"$ref":"#/components/schemas/PresetRegion"},{"type":"null"}]""",
    """schema ImportResult2 (next: ImportResult).required: only next lists roots, presets, skipped, skippedCount, removed""",
    """schema Period (next: Span).title: master Period, next Span""",
    """schema SkippedPeriod.properties.reason: master states {"type":"string","enum":["no_span","ends_before_start","out_of_range","implausible_span"]}, next refers to Skip"""
  )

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

  def notYet: Vector[String] = problemData ++ aboutParts ++ uiConfigParts

  def titles: Vector[String] = Vector(
    "schema BuildStamp (next: Build).title: master BuildStamp, next Build",
    "schema ConfigFileInfo (next: ConfigFile).title: master ConfigFileInfo, next ConfigFile",
    "schema JobCounts (next: Jobs).title: master JobCounts, next Jobs",
    "schema DebounceConfig (next: Debounce).title: master DebounceConfig, next Debounce",
    "schema EventsUiConfig (next: Events).title: master EventsUiConfig, next Events",
    "schema MapStartConfig (next: MapStart).title: master MapStartConfig, next MapStart",
    "schema MapTilesUiConfig (next: MapTiles).title: master MapTilesUiConfig, next MapTiles",
    "schema TimeConfig (next: Time).title: master TimeConfig, next Time"
  )

  def uiConfigParts: Vector[String] = Vector(
    """schema UiConfig.properties: only master has agentsEnabled = {"type":"boolean"}""",
    """schema UiConfig.properties: only master has baseMapSource = {"type":"string"}""",
    """schema UiConfig.properties: only master has mapLanguage = {"type":"string"}""",
    """schema UiConfig.properties: only master has plugins = {"$ref":"#/components/schemas/PluginsReport"}"""
  )

  def aboutParts: Vector[String] = Vector(
    "schema About.properties: only master has acquireRecheck = " +
      """{"anyOf":[{"$ref":"#/components/schemas/RecheckStatus"},{"type":"null"}]}""",
    "schema About.properties: only master has agentLease = " +
      """{"anyOf":[{"$ref":"#/components/schemas/AgentLeaseInfo"},{"type":"null"}]}""",
    "schema About.properties: only master has counts = " +
      """{"anyOf":[{"$ref":"#/components/schemas/CorpusCounts"},{"type":"null"}]}""",
    "schema About.properties: only master has lastBackup = " +
      """{"anyOf":[{"$ref":"#/components/schemas/Info1"},{"type":"null"}]}""",
    "schema About.properties: only master has lastBackupAgeSeconds = " +
      """{"type":["integer","null"],"format":"int64"}""",
    """schema About.properties: only master has plugins = {"$ref":"#/components/schemas/PluginsReport"}""",
    """schema About.properties: only master has storage = {"$ref":"#/components/schemas/Report"}""",
    "schema About.properties: only master has upstreams = " +
      """{"type":"array","items":{"$ref":"#/components/schemas/UpstreamQuota"}}"""
  )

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
    "schema ReloadReport.required: only next lists applied, restartOnly, rebuilt, plugins, draining, errors, warnings",
    "schema About.required: only next lists problems, configFile",
    "schema BuildStamp (next: Build).required: only next lists dirty",
    """schema ConfigFileInfo (next: ConfigFile): only next has required = ["loaded","unknownKeys"]""",
    "schema JobCounts (next: Jobs): only next has required = " +
      """["queued","running","done","failed","paused","cancelled"]""",
    """schema MapStartConfig (next: MapStart): only next has required = ["mode","lat","lon","zoom","label"]""",
    """schema MapTilesUiConfig (next: MapTiles): only next has required = ["maxZoom","playbackBucketSeconds"]""",
    "schema UiConfig.required: only next lists mapTiles, countersPollSeconds, jobPollMs, keyRequired, tilesTone, " +
      "docsUrl, mapStart, setupDue, buildId"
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
