package com.histmersion
package server

import api.kernel.operation.Operation
import api.kernel.problem.Error

import com.github.plokhotnyuk.jsoniter_scala.core.{readFromString, writeToString}
import hearth.kindlings.jsoniterjson.Json
import hearth.kindlings.jsoniterjson.codec.JsonCodec
import hearth.kindlings.tapiropenapijsoniter.OpenApiJsoniter
import munit.FunSuite
import sttp.model.StatusCode
import sttp.tapir.{statusCode, EndpointIO, EndpointOutput}
import sttp.tapir.docs.openapi.{OpenAPIDocsInterpreter, OpenAPIDocsOptions}
import sttp.tapir.internal.RichEndpointOutput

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

  test(
    "the instance, settings, personal, library, periods, places and article-slugs operations differ from master's only where listed"
  ):
    val found = OpenApiComparison(master = master, next = document).differences(compared)
    assertNoDiff(found.sorted.mkString("\n"), (intended ++ notYet).sorted.mkString("\n"))

  test("the wire Error's outcome replaces master's code, as migration.md §6 records"):
    val found = OpenApiComparison(master = master, next = document).differences(compared)
    assertEquals(found.filter(_.startsWith("schema Error")).filterNot(notYet.contains), errorOutcome)

  test("the frozen master excerpt omits the two acquisition inspection definitions that next supplies"):
    val before = master
    val after = document
    Vector("RecheckStatus" -> "Recheck", "UpstreamQuota" -> "Upstream").foreach { (oldName, newName) =>
      assertEquals(OpenApiComparison.at(before, "components", "schemas", oldName), None)
      assert(OpenApiComparison.at(after, "components", "schemas", newName).isDefined)
    }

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
      "/api/reading",
      "/api/reading/opened",
      "/api/reading/unread",
      "/api/sources/{citekey}/passages",
      "/api/sources/{citekey}/lint",
      "/api/sources/{citekey}/lint/fix",
      "/api/citekeys",
      "/api/source-aliases",
      "/api/neighbors/{citekey}",
      "/api/graph/{citekey}",
      "/api/contradictions",
      "/api/query",
      "/api/schema/tables",
      "/api/periods",
      "/api/periods/{id}",
      "/api/periods/seed",
      "/api/periods/import",
      "/api/periods/fetch",
      "/api/events/catalogues",
      "/api/places",
      "/api/places/geo",
      "/api/places/names",
      "/api/places/overrides",
      "/api/places/{id}",
      "/api/places/{id}/children",
      "/api/places/{id}/footprints",
      "/api/places/{id}/links",
      "/api/places/{id}/tree",
      "/api/places/{id}/names",
      "/api/places/{id}/names/remove",
      "/api/places/{id}/override",
      "/api/places/{id}/merge",
      "/api/places/{id}/remove",
      "/api/places/{id}/rename",
      "/api/site-types/refine",
      "/api/article-slugs",
      "/api/sources/{citekey}/articles",
      "/api/resolve/{id}",
      "/api/data/credits",
      "/api/data/storage",
      "/api/jobs/{id}/pause",
      "/api/jobs/{id}/resume",
      "/api/jobs/{id}/cancel",
      "/api/basemap",
      "/api/basemap/fetch",
      "/api/basemap/{layer}/{z}/{x}/{y}"
    )

  def intended: Vector[String] =
    errorOutcome ++ session ++ statedFields ++ enumerations ++ titles ++ bookmarks ++ notes ++ reading ++ library ++
      formatting ++ query ++ periods ++ places ++ placeWrites ++ inspectionExcerpt ++ events ++
      Vector(
        "/api/events/catalogues: only next serves it",
        "/api/article-slugs: only next serves it",
        "/api/sources/{citekey}/articles: only next serves it",
        "/api/resolve/{id}: only next serves it",
        "/api/data/credits: only next serves it",
        "/api/data/storage: only next serves it"
      ) ++ basemap ++ jobControls

  def query: Vector[String] = Vector(
    retitled(master = "QueryRequest", next = "Asked"),
    retitled(master = "QueryResult", next = "Query"),
    "schema SchemaColumn (next: Field3).title: master SchemaColumn, next Field",
    retitled(master = "SchemaTable", next = "Table"),
    retitled(master = "SchemaTables", next = "Tables")
  )

  def jobControls: Vector[String] = Vector(
    "/api/jobs/{id}/pause: only next serves it",
    "/api/jobs/{id}/resume: only next serves it",
    "/api/jobs/{id}/cancel: only next serves it"
  )

  private def edgeKinds: String =
    """["references","challenges","refutes","updates","superseded_by","supersedes","confirms","cites",""" +
      """"foundational_for","compilation_of","review_of","verifies"]"""

  private def statuses: String =
    """["foundational","current","contested","superseded","debunked","retracted","unassessed"]"""

  private def referred(schema: String, property: String, stated: String, ref: String): String =
    s"schema $schema.properties.$property: master states $stated, next refers to $ref"

  private def optionalReferred(schema: String, property: String, values: Option[String], ref: String): Vector[String] =
    values.map(listed => s"schema $schema.properties.$property: only master has enum = $listed").toVector ++ Vector(
      s"""schema $schema.properties.$property: only master has type = ["string","null"]""",
      s"""schema $schema.properties.$property: only next has anyOf = [{"$$ref":"#/components/schemas/$ref"},""" +
        """{"type":"null"}]"""
    )

  private def retitled(master: String, next: String): String =
    s"schema $master (next: $next).title: master $master, next ${next.stripSuffix("1")}"

  def library: Vector[String] =
    val row = "ContradictionRow (next: Row1)"
    val node = "GraphNode (next: Node)"
    val neighbor = "NeighborRow (next: Neighbor)"
    val link = "GraphLink (next: Link1)"
    val edgeKind = "Kind3"
    Vector(
      s"""/api/neighbors/{citekey}.get.parameters[1].schema.items: master states {"type":"string"}, next refers to $edgeKind""",
      """/api/neighbors/{citekey}.get.responses: only next has 400 = {"description":"Invalid value for: query """ +
        """parameter kind","content":{"application/json":{"schema":{"$ref":"#/components/schemas/Error"}}}}""",
      referred(schema = "Agent", property = "kind", stated = """{"type":"string"}""", ref = "Runner"),
      referred(schema = "Creation", property = "kind", stated = """{"type":"string"}""", ref = "Kind2"),
      referred(schema = row, property = "status", stated = s"""{"type":"string","enum":$statuses}""", ref = "Status1"),
      referred(schema = link, property = "kind", stated = s"""{"type":"string","enum":$edgeKinds}""", ref = edgeKind),
      referred(schema = neighbor, property = "direction", stated = """{"type":"string"}""", ref = "Direction"),
      referred(
        schema = neighbor,
        property = "kind",
        stated = s"""{"type":"string","enum":$edgeKinds}""",
        ref = edgeKind
      ),
      referred(
        schema = neighbor,
        property = "target",
        stated = """{"type":"string","enum":["source","article","unresolved"]}""",
        ref = "Target1"
      ),
      s"schema $neighbor.properties.createdAt: only next has format = date-time",
      s"schema $neighbor.required: only next lists target",
      s"schema $node.required: only next lists depth",
      retitled(master = "ContradictionRow", next = "Row1"),
      retitled(master = "ContradictionsResult", next = "Contradictions"),
      retitled(master = "GraphLink", next = "Link1"),
      retitled(master = "GraphNode", next = "Node"),
      retitled(master = "MatchSpan", next = "Span1"),
      retitled(master = "NeighborRow", next = "Neighbor"),
      retitled(master = "PassageHit", next = "Hit1"),
      retitled(master = "PassageResult", next = "Passages")
    ) ++
      optionalReferred(schema = "Creation", property = "surface", values = None, ref = "Surface") ++
      optionalReferred(schema = row, property = "direction", values = None, ref = "Direction") ++
      optionalReferred(schema = row, property = "kind", values = Some(edgeKinds), ref = edgeKind) ++
      optionalReferred(schema = row, property = "otherStatus", values = Some(statuses), ref = "Status1") ++
      optionalReferred(schema = node, property = "status", values = Some(statuses), ref = "Status1") ++
      optionalReferred(schema = neighbor, property = "status", values = Some(statuses), ref = "Status1")

  private def kindStated(schema: String): String =
    s"""schema $schema.properties.kind: master states {"type":"string","enum":["source","article","event",""" +
      """"place","picture","goal","view","point","period"]}, next refers to Kind1"""

  private def wordReferred(path: String, index: Int, schema: String): Vector[String] =
    Vector(
      s"""$path.get.parameters[$index].schema: only master has type = ["string","null"]""",
      s"""$path.get.parameters[$index].schema: only next has anyOf = [{"$$ref":"#/components/schemas/$schema"},""" +
        """{"type":"null"}]"""
    )

  def reading: Vector[String] =
    wordReferred(path = "/api/reading", index = 0, schema = "Kind1") ++
      wordReferred(path = "/api/reading", index = 1, schema = "Show") ++
      wordReferred(path = "/api/reading/unread", index = 0, schema = "Kind1") ++
      Vector(
        "/api/reading.get.responses.400.description: master Invalid value for: query parameter limit, " +
          "next Invalid value for: query parameter kind, Invalid value for: query parameter show, " +
          "Invalid value for: query parameter limit",
        "/api/reading/unread.get.responses.400.description: master Invalid value for: query parameter limit, " +
          "Invalid value for: query parameter offset, next Invalid value for: query parameter kind, " +
          "Invalid value for: query parameter limit, Invalid value for: query parameter offset",
        kindStated("ReadMark"),
        kindStated("ReadOpened"),
        kindStated("Set"),
        kindStated("UnreadRow (next: Row)"),
        "schema ReadMark.properties.openedAt: only next has format = date-time",
        "schema ReadMark.properties.readAt: only next has format = date-time",
        "schema ReadMark.required: only next lists read",
        "schema UnreadPage.required: only next lists offset",
        "schema UnreadRow (next: Row).required: only next lists authors",
        "schema UnreadRow (next: Row).title: master UnreadRow, next Row"
      )
  def basemap: Vector[String] = Vector(
    "schema InitPlan: only next has required = [\"gazetteer\",\"periodPresets\",\"fetch\",\"check\"]",
    "schema JobDetail.properties.vacuum: only master has anyOf = [{\"$ref\":\"#/components/schemas/VacuumPlan\"},{\"type\":\"null\"}]",
    "schema JobDetail.properties.vacuum: only next has type = [\"string\",\"null\"]",
    "schema JobDetail.properties: only next has basemap = {\"type\":[\"string\",\"null\"]}",
    "schema JobDetail: only next has required = [\"skippedPeriodCount\",\"skippedPeriods\"]",
    "schema JobInfo.properties.acquireItem.type: only master lists integer",
    "schema JobInfo.properties.acquireItem.type: only next lists string",
    "schema JobInfo.properties.acquireItem: only master has format = int32",
    "schema JobInfo.required: only next lists createdAt, updatedAt",
    "schema LayerInfo.properties.error: only master has anyOf = [{\"$ref\":\"#/components/schemas/Problem\"},{\"type\":\"null\"}]",
    "schema LayerInfo.properties.error: only next has type = [\"string\",\"null\"]",
    "schema LayerInfo.required: only next lists bytes, attribution, focus, dropped",
    "schema SkippedPeriod (next: SkippedPeriod1).properties.reason: only master has enum = [\"no_span\",\"ends_before_start\",\"out_of_range\",\"implausible_span\"]",
    "schema Status2.required: only next lists mapMaxZoom, freeBytes, hints, styles, regions",
    "schema StyleState.required: only next lists missing"
  )

  def places: Vector[String] = Vector(
    "/api/places.get.parameters[0]: only next has description = label or name substring, case-insensitive; under 3 chars matches the folded key",
    "/api/places.get.parameters[1]: only next has description = signed year the gazetteer is read at (BCE negative)",
    "/api/places.get.parameters[2]: only next has description = how many hits to return",
    "/api/places/geo.get.parameters[0]: only next has description = only places of this kind, e.g. region or site",
    "/api/places/geo.get.parameters[1]: only next has description = signed year the shapes are shown at (BCE negative)",
    "/api/places/geo.get.parameters[2]: only next has description = how many features to return",
    "/api/places/geo.get.parameters[3]: only next has description = signed window start (BCE negative)",
    "/api/places/geo.get.parameters[4]: only next has description = signed window end (BCE negative)",
    "/api/places/geo.get.parameters[5]: only next has description = which moment of the window to show: mid, start, end, earliest, latest",
    "/api/places/names.get.parameters[0]: only next has description = only this place's names added by hand",
    "/api/places/overrides.get.parameters[0]: only next has description = only this place's override",
    "/api/places/{id}.get.parameters[1]: only next has description = signed year the hierarchy is read at (BCE negative)",
    "/api/places/{id}.get.parameters[2]: only next has description = also answer what the corpus holds for the place and its descendants",
    "/api/places/{id}/children.get.parameters[1]: only next has description = signed year the hierarchy is read at (BCE negative)",
    "/api/places/{id}/footprints.get.parameters[1]: only next has description = only footprints covering this signed year (BCE negative)",
    "/api/places/{id}/tree.get.parameters[1]: only next has description = signed year the hierarchy is read at (BCE negative)",
    "/api/places/{id}/tree.get.parameters[2]: only next has description = how many levels of descendants to include",
    "schema Creation (next: Creator).properties.agent: only master has anyOf = [{\"$ref\":\"#/components/schemas/Agent\"},{\"type\":\"null\"}]",
    "schema Creation (next: Creator).properties.agent: only next has type = [\"string\",\"null\"]",
    "schema Creation (next: Creator).title: master Creation, next Creator",
    "schema Hit1 (next: Hit).properties.dating: master states {\"type\":\"string\",\"enum\":[\"stated\",\"end-only\",\"unknown\"]}, next refers to Dating",
    "schema Hit1 (next: Hit).required: only next lists contested, dating",
    "schema ManualPlaceName (next: ManualName).title: master ManualPlaceName, next ManualName",
    "schema MediaThumb (next: Media).title: master MediaThumb, next Media",
    "schema MediaThumb (next: Media): only master has properties = {\"uid\":{\"type\":\"string\"},\"role\":{\"type\":\"string\"},\"url\":{\"type\":\"string\"},\"credit\":{\"type\":\"string\"},\"license\":{\"type\":[\"string\",\"null\"]},\"licenseUrl\":{\"type\":[\"string\",\"null\"]},\"sourceUrl\":{\"type\":[\"string\",\"null\"]},\"width\":{\"type\":[\"integer\",\"null\"],\"format\":\"int32\"},\"height\":{\"type\":[\"integer\",\"null\"],\"format\":\"int32\"}}",
    "schema MediaThumb (next: Media): only master has required = [\"uid\",\"role\",\"url\",\"credit\"]",
    "schema PlaceDetail (next: Detail1).properties.locationPrecision: master states {\"type\":\"string\",\"enum\":[\"stated\",\"grid-cell\"]}, next refers to LocationPrecision",
    "schema PlaceDetail (next: Detail1).properties.timeBasis: master states {\"type\":\"string\",\"enum\":[\"dated\",\"timeless\",\"modern\",\"grouping\",\"findings\"]}, next refers to TimeBasis",
    "schema PlaceDetail (next: Detail1).required: only next lists contested, footprints, links, types, hasBoundary, descriptions, timeBasis, locationPrecision, media, record",
    "schema PlaceDetail (next: Detail1).title: master PlaceDetail, next Detail",
    "schema Record: only next has required = [\"designations\",\"periods\",\"registers\"]",
    "schema Summary1 (next: Summary).properties.dating: master states {\"type\":\"string\",\"enum\":[\"stated\",\"end-only\",\"unknown\"]}, next refers to Dating",
    "schema Summary1 (next: Summary).required: only next lists contested, dating",
    "schema Description.required: only next lists lang, source",
    "schema Footprint.properties.accuracyM.format: master float, next double",
    "schema Footprint.properties.period: master states {\"anyOf\":[{\"$ref\":\"#/components/schemas/Period\"},{\"type\":\"null\"}]}, next refers to Period",
    "schema Footprint.required: only next lists role, period",
    "schema Link.required: only next lists relation",
    "schema Period.properties.end.type: master integer, next [\"integer\",\"null\"]",
    "schema Period.properties.start.type: master integer, next [\"integer\",\"null\"]",
    "schema Period: only master has required = [\"start\",\"end\"]",
    "schema Record.properties.periods.items: master states {\"type\":\"string\"}, next refers to RecordPeriod",
    "schema TreeRow.required: only next lists contested"
  )

  def placeWrites: Vector[String] = Vector(
    """/api/site-types/refine.post.responses: only master has 202 = {"description":"","content":{"application/json":{"schema":{"$ref":"#/components/schemas/JobInfo"}}}}""",
    """/api/site-types/refine.post.responses: only next has 200 = {"description":"","content":{"application/json":{"schema":{"$ref":"#/components/schemas/SiteTypesRefineResult"}}}}""",
    """schema Request4 (next: RefineBody).properties.dryRun.type: master boolean, next ["boolean","null"]""",
    """schema Request4 (next: RefineBody).properties.refresh.type: master boolean, next ["boolean","null"]""",
    """schema Request4 (next: RefineBody).properties: only master has createdBy = {"anyOf":[{"$ref":"#/components/schemas/By"},{"type":"null"}]}""",
    """schema Request4 (next: RefineBody).properties: only master has via = {"type":["string","null"]}""",
    "schema Request4 (next: RefineBody).title: master Request, next RefineBody",
    "schema Add (next: AddBody).properties.kind: only master has description = one of region, polity, site, feature, people",
    """schema Add (next: AddBody).properties.names.type: master array, next ["array","null"]""",
    "schema Add (next: AddBody).properties.source: only master has description = where the coordinates come from (a gazetteer id, a map, a publication)",
    """schema Add (next: AddBody).properties: only master has createdBy = {"anyOf":[{"$ref":"#/components/schemas/By"},{"type":"null"}]}""",
    """schema Add (next: AddBody).properties: only master has via = {"type":["string","null"]}""",
    "schema Add (next: AddBody).title: master Add, next AddBody",
    "schema LabelRename (next: RenameBody).title: master LabelRename, next RenameBody",
    """schema LabelRenamed (next: Renamed).properties.entity: only master has enum = ["source","finding","article","article-version","asset","asset-link","attestation","event","goal","queue-item","place","period"]""",
    "schema LabelRenamed (next: Renamed).required: only next lists rewritten",
    "schema LabelRenamed (next: Renamed).title: master LabelRenamed, next Renamed",
    "schema MergeIn (next: MergeBody).properties.into: only master has description = the id of the place it is the same as",
    "schema MergeIn (next: MergeBody).title: master MergeIn, next MergeBody",
    "schema NameAdd (next: NameBody).title: master NameAdd, next NameBody",
    "schema NameChanged.required: only next lists wasImported",
    "schema NameRemove (next: NameBody).title: master NameRemove, next NameBody",
    "schema OverrideSet (next: OverrideBody).properties.kind: only master has description = one of region, polity, site, feature, people",
    "schema OverrideSet (next: OverrideBody).properties.pointLat: only master has description = latitude of the place's corrected point (with pointLon); only for a place known by a point",
    "schema OverrideSet (next: OverrideBody).properties.pointLon: only master has description = longitude of the place's corrected point (with pointLat)",
    "schema OverrideSet (next: OverrideBody).properties.reason: only master has description = why: the evidence the decision rests on (required with a point: where the point comes from)",
    """schema OverrideSet (next: OverrideBody).properties.reset.type: master boolean, next ["boolean","null"]""",
    """schema OverrideSet (next: OverrideBody).properties: only master has createdBy = {"anyOf":[{"$ref":"#/components/schemas/By"},{"type":"null"}]}""",
    """schema OverrideSet (next: OverrideBody).properties: only master has via = {"type":["string","null"]}""",
    "schema OverrideSet (next: OverrideBody).title: master OverrideSet, next OverrideBody",
    "schema RemoveIn (next: RemoveBody).title: master RemoveIn, next RemoveBody"
  )

  def events: Vector[String] = Vector(
    """schema Counts1 (next: Corrections): only next has required = ["kept","retired","conflicts"]""",
    "schema Counts1 (next: Corrections).title: master Counts, next Corrections",
    "schema EventCount (next: ByKind).title: master EventCount, next ByKind",
    "schema EventCount (next: Skipped).title: master EventCount, next Skipped",
    "schema EventImportReport.required: only next lists licence, citation, records, kept, created, merged, matched, updated, pending, failed, skipped, byKind, parts, requests, corrections, matchedEvents",
    """schema EventRederiveReport.properties: only master has after = {"type":"array","items":{"$ref":"#/components/schemas/EventCount"}}""",
    """schema EventRederiveReport.properties: only master has before = {"type":"array","items":{"$ref":"#/components/schemas/EventCount"}}""",
    """schema EventRederiveReport.properties: only master has dryRun = {"type":"boolean"}""",
    """schema EventRederiveReport.properties: only master has fromRaw = {"type":"integer","format":"int32"}""",
    """schema EventRederiveReport.properties: only master has offMap = {"type":"integer","format":"int32"}""",
    "schema EventRederiveReport.required: only master lists dryRun",
    "schema EventRederiveReport.required: only next lists records, changed, updated, corrections, examples"
  )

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
    "schema About.properties: only master has agentLease = " +
      """{"anyOf":[{"$ref":"#/components/schemas/AgentLeaseInfo"},{"type":"null"}]}""",
    "schema About.properties: only master has counts = " +
      """{"anyOf":[{"$ref":"#/components/schemas/CorpusCounts"},{"type":"null"}]}""",
    "schema About.properties: only master has lastBackup = " +
      """{"anyOf":[{"$ref":"#/components/schemas/Info1"},{"type":"null"}]}""",
    "schema About.properties: only master has lastBackupAgeSeconds = " +
      """{"type":["integer","null"],"format":"int64"}""",
    """schema About.properties: only master has plugins = {"$ref":"#/components/schemas/PluginsReport"}""",
    """schema About.properties: only master has storage = {"$ref":"#/components/schemas/Report"}"""
  )

  def inspectionExcerpt: Vector[String] = Vector(
    "schema RecheckStatus (next: Recheck): a schema is missing",
    "schema UpstreamQuota (next: Upstream): a schema is missing"
  )

  def errorOutcome: Vector[String] = Vector(
    "schema Error.required: only next lists outcome",
    """schema Error.properties: only master has code = {"type":["string","null"]}""",
    """schema Error.properties: only next has outcome = {"$ref":"#/components/schemas/Outcome"}"""
  )

  def session: Vector[String] = Vector("/api/session: only next serves it")

  def statedFields: Vector[String] = Vector(
    "schema RecheckJob.required: only next lists upTo, since, by",
    "schema Health.required: only next lists warnings",
    "schema Page1 (next: Page): only next has required = " +
      """["exists","version","sections","problems","restartable","setupDue"]""",
    "schema Section.required: only next lists doc, fields",
    "schema Field.required: only next lists doc, source",
    "schema Write.required: only next lists literalConsent, reload",
    "schema Written.required: only next lists changed, unchanged, version, created, restart, warnings, restartable",
    "schema ReloadReport.required: only next lists applied, restartOnly, rebuilt, plugins, draining, errors, warnings",
    "schema About.required: only next lists problems, configFile, upstreams",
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

  def formatting: Vector[String] = Vector(
    "/api/sources/{citekey}/lint: only next serves it",
    "/api/sources/{citekey}/lint/fix: only next serves it"
  )
