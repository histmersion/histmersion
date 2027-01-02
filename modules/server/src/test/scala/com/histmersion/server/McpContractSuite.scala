package com.histmersion
package server

import util.runtime.Scope
import util.settings.Access

import com.github.plokhotnyuk.jsoniter_scala.core.readFromString
import hearth.kindlings.jsoniterjson.Json
import hearth.kindlings.jsoniterjson.codec.JsonCodec
import munit.FunSuite
import sttp.client4.{basicRequest, DefaultSyncBackend, UriContext}
import sttp.tapir.server.netty.sync.NettySyncServer

final class McpContractSuite extends FunSuite:
  import McpContractSuite.*

  private val reference = "histmersion { server { port = 8000 } }"

  private def loopback: Access.Network = Access.Written("127.0.0.0/8").network.getOrElse(fail("no network"))

  private def listed: Json =
    val composition = TestComposition(reference, Vector(loopback), TestComposition.owner).composition
    val options = composition.options
    val served = composition.served.toList
    val body = Scope.supervised {
      val server = NettySyncServer(options).host("127.0.0.1").port(0)
      val binding = summon[Scope].lending(server.addEndpoints(served).start())
      val backend = DefaultSyncBackend()
      try
        basicRequest
          .post(uri"http://127.0.0.1:${binding.port}/mcp")
          .header("Content-Type", "application/json")
          .body("""{"jsonrpc":"2.0","id":1,"method":"tools/list"}""")
          .send(backend)
          .body
          .fold(identity, identity)
      finally backend.close()
    }
    readFromString(body)(using JsonCodec.jsonValueCodec)

  private def master: Json =
    val stream = getClass.getResourceAsStream("/contract/master-4bbd94b98/mcp-tools.json")
    try readFromString(String(stream.readAllBytes(), "UTF-8"))(using JsonCodec.jsonValueCodec)
    finally stream.close()

  test(
    "tools/list differs from master's for the instance, settings, personal, library, periods, places, events, gazetteer, jobs and evidence tools only where named"
  ):
    val actual = differences(master = tools(master), next = tools(listed)).sorted
    val expected = differs.keys.toVector.sorted
    assertEquals(
      actual,
      expected,
      s"unexpected: ${actual.diff(expected).mkString(", ")}; missing: ${expected.diff(actual).mkString(", ")}"
    )

  test("a tool master offered opens with master's description, up to its first dash, unless named as reworded"):
    val before = descriptions(master)
    val after = descriptions(listed)
    val common = before.keys.filter(after.contains).toVector.sorted
    assertEquals(
      common,
      Vector(
        "add_place",
        "bookmarks",
        "contradictions",
        "export_source",
        "facets",
        "geo_when",
        "get_source",
        "graph",
        "histogram",
        "neighbors",
        "notes",
        "passages",
        "patch_source",
        "periods",
        "place_names",
        "place_override",
        "places",
        "put_source",
        "query",
        "schema",
        "search"
      )
    )
    common.filterNot(name => reworded.contains(name) || name == "periods" || name == "places").foreach { name =>
      val opening = before(name).takeWhile(_ != '—')
      assert(after(name).startsWith(opening), s"$name: ${after(name)}")
    }

object McpContractSuite:
  private def grouping: String = "Grouping is served by histogram with by, depth, asOf and samples"

  private def goalFilter: String =
    "master's REST filter took goal (only a goal's linked sources); next offers it on the tool too (G4)"

  private def statementBody: String = "The statement is the JSON body argument with one sql field"

  final case class Inputs(properties: Vector[String], required: Vector[String])

  private def at(document: Json, keys: String*): Option[Json] =
    keys.foldLeft(Option(document))((found, key) => found.flatMap(_.asObject).flatMap(_(key)))

  private def names(json: Option[Json]): Vector[String] =
    json.flatMap(_.asArray).toVector.flatten.flatMap(_.asString)

  def tools(document: Json): Vector[(String, Inputs)] =
    at(document, "result", "tools").flatMap(_.asArray).toVector.flatten.flatMap { tool =>
      at(tool, "name").flatMap(_.asString).map { name =>
        name -> Inputs(
          properties = at(tool, "inputSchema", "properties").flatMap(_.asObject).toVector.flatMap(_.keys),
          required = names(at(tool, "inputSchema", "required"))
        )
      }
    }

  def descriptions(document: Json): Map[String, String] =
    at(document, "result", "tools")
      .flatMap(_.asArray)
      .toVector
      .flatten
      .flatMap(tool => at(tool, "name").flatMap(_.asString).zip(at(tool, "description").flatMap(_.asString)))
      .toMap

  def differences(master: Vector[(String, Inputs)], next: Vector[(String, Inputs)]): Vector[String] =
    val before = master.toMap
    val after = next.toMap
    val onlyMaster = master.map(_._1).filterNot(after.contains).map(name => s"$name: only master offers it")
    val onlyNext = next.map(_._1).filterNot(before.contains).map(name => s"$name: only next offers it")
    val both = master.map(_._1).filter(after.contains).flatMap { name =>
      val (was, is) = (before(name), after(name))
      was.properties.filterNot(is.properties.contains).map(p => s"$name: argument $p only on master") ++
        is.properties.filterNot(was.properties.contains).map(p => s"$name: argument $p only on next") ++
        was.required.filterNot(is.required.contains).map(p => s"$name: $p required only on master") ++
        is.required.filterNot(was.required.contains).map(p => s"$name: $p required only on next")
    }
    onlyMaster ++ onlyNext ++ both

  def differs: Map[String, String] = Map(
    "activity: only next offers it" -> "G8 restores master's merged activity feed, absent from this frozen M2 excerpt",
    "approval_digest: only next offers it" -> "M9 S8 exposes the approval digest through the shared controller",
    "decide_approval: only next offers it" -> "M9 S8 exposes the final approval decision through the shared controller",
    "decide_approvals: only next offers it" -> "M9 S8 exposes bounded bulk decisions through the shared controller",
    "list_approvals: only next offers it" -> "M9 S8 restores approval reads absent from this frozen M2 excerpt",
    "media_covers: only next offers it" -> "D6 projects the source pictures run through its shared REST operation",
    "media_covers_job: only next offers it" -> "D6 projects the source pictures job through its shared REST operation",
    "media_providers: only next offers it" -> "M7 S7 projects the collection listing through its shared REST operation",
    "media_import: only next offers it" -> "M7 S7 projects the import preview and single-target apply through its shared REST operation",
    "media_import_job: only next offers it" -> "M7 S7 projects the import job through its shared REST operation",
    "asset_links: only next offers it" -> "M7 restores semantic link reads absent from this frozen M2 excerpt",
    "create_asset_link: only next offers it" -> "D6 declares semantic link creation separately from its read operation",
    "delete_asset_link: only next offers it" -> "M7 restores semantic link deletion absent from this frozen M2 excerpt",
    "assets: only next offers it" -> "M7 restores source figure listing absent from this frozen M2 excerpt",
    "get_asset: only next offers it" -> "D6 projects the source figure metadata REST read through the shared registry",
    "patch_asset: only next offers it" -> "M7 restores the revisioned metadata write absent from this frozen M2 excerpt",
    "media: only next offers it" -> "D6 projects the picture list REST read through the shared registry",
    "media_facets: only next offers it" -> "D6 projects picture facet counts through the shared registry",
    "media_geo: only next offers it" -> "D6 projects the located-picture REST read through the shared registry",
    "get_media: only next offers it" -> "D6 projects the picture detail REST read through the shared registry",
    "backup: only next offers it" -> "M8 S2 registers backup creation; the frozen master excerpt predates data operations",
    "backup_status: only next offers it" -> "M8 S2 projects the shared backup status operation onto MCP",
    "backups: only next offers it" -> "M8 S2 lists archives; binary downloads remain explicitly excluded from MCP",
    "merge_plan: only next offers it" -> "M8 S7 projects read-only kept-bundle planning through its shared operation",
    "bundle_import: only next offers it" -> "M8 S8 projects coordinated direct and kept imports and dry runs through one shared operation",
    "merge_apply: only next offers it" -> "M8 S9 projects the backup-first apply job through its shared REST and CLI operation",
    "merge_apply_status: only next offers it" -> "M8 S9 projects the dedicated apply job status through its shared operation",
    "merge_resolutions: only next offers it" -> "M8 S7 projects YAML resolution parsing through its shared operation",
    "merge_session: only next offers it" -> "M8 S7 exposes saved resolution reads; revision-checked writes remain REST and CLI",
    "merges: only next offers it" -> "M8 S7 restores master's read-only history tool, absent from this frozen M2 excerpt",
    "vacuum: only next offers it" -> "M8 S3 registers vacuum; the frozen master excerpt predates maintenance operations",
    "maintenance_status: only next offers it" -> "M8 S3 exposes the requested maintenance status without a write grant",
    "event_catalogues: only next offers it" ->
      "the read-only event catalogue listing projects the same operation as REST and the CLI (S7, G72)",
    "collection_list: only next offers it" -> "A3 exposes the collection catalogue through its typed descriptor",
    "collection_info: only next offers it" -> "A3 exposes collection capabilities and reachability",
    "collection_search: only next offers it" -> "A3 exposes collection search through its typed descriptor",
    "collection_import: only next offers it" -> "A3 exposes collection imports through the library's write grant",
    "collection_link: only next offers it" -> "A3 exposes Calibre linking through the library's write grant",
    "collection_push: only next offers it" -> "A3 exposes stored-original push through the library's write grant",
    "collection_update: only next offers it" -> "A3 exposes a linked entry's metadata update",
    "collection_update_all: only next offers it" -> "A3 exposes preview and apply for linked Calibre metadata",
    "collection_set: only next offers it" -> "A3 exposes explicit Calibre metadata fields",
    "collection_audit: only next offers it" -> "A3 exposes the linked-entry audit",
    "collection_gaps: only next offers it" -> "A3 exposes classified collection gaps",
    "collection_sync: only next offers it" -> "A3 exposes collection sync preview and apply",
    "calibre_gaps: only next offers it" -> "A3 exports unlinked records for the client-side provider",
    "run_counts: only next offers it" -> "rehearsal F12: the page header counts the moving runs without listing them",
    "calibre_meta: only next offers it" -> "A3 exports one source's collection metadata",
    "calibre_pushed: only next offers it" -> "A3 records a client-side provider's returned id",
    "archive_search: only next offers it" -> "A3 exposes archive.org search through its typed descriptor",
    "archive_info: only next offers it" -> "A3 exposes archive.org item metadata",
    "archive_import: only next offers it" -> "A3 exposes public archive.org imports; lending-only items are refused",
    "ingest_doi: only next offers it" ->
      "A2 adds the legal-only identifier ingest; the frozen M2 excerpt contains no acquisition tools",
    "ingest: only next offers it" ->
      "W6a restores master's ingest of a corpus file or inline bytes, absent from this frozen M2 excerpt",
    "rename_article: only next offers it" -> "R9 restores master's rename_label for an article through its operation",
    "event_rename: only next offers it" -> "M6 restores master's rename_label for an event through its operation",
    "place_rename: only next offers it" -> "M6 restores master's rename_label for a place through its operation",
    "place_merge: only next offers it" -> "G-N5 restores master's place_override mergeInto through its own operation",
    "place_remove: only next offers it" -> "G-N5 restores master's place_override remove through its own operation",
    "goal_rename: only next offers it" -> "M9 restores master's rename_label for a goal through its operation",
    "lint_text: only next offers it" -> "S11 restores master's lint of unsaved text through its shared operation",
    "search: argument query only on master" -> "the REST query parameter's name, q, is the argument's",
    "search: argument q only on next" -> "the REST query parameter's name, q, is the argument's",
    "search: argument tags only on master" -> "the REST query parameter's name, tag (repeated), is the argument's",
    "search: argument tag only on next" -> "the REST query parameter's name, tag (repeated), is the argument's",
    "search: argument authors only on master" -> "the REST query parameter's name, author (repeated), is the argument's",
    "search: argument author only on next" -> "the REST query parameter's name, author (repeated), is the argument's",
    "search: argument places only on master" -> "the REST query parameter's name, place (repeated), is the argument's",
    "search: argument place only on next" -> "the REST query parameter's name, place (repeated), is the argument's",
    "search: argument topics only on master" -> "the REST query parameter's name, topic (repeated), is the argument's",
    "search: argument topic only on next" -> "the REST query parameter's name, topic (repeated), is the argument's",
    "search: argument goal only on next" -> goalFilter,
    "facets: argument goal only on next" -> goalFilter,
    "histogram: argument goal only on next" -> goalFilter,
    "geo_when: argument goal only on next" -> goalFilter,
    "search: argument groupBy only on master" -> grouping,
    "search: argument depth only on master" -> grouping,
    "search: argument asOf only on master" -> grouping,
    "search: argument samples only on master" -> grouping,
    "geo_when: argument query only on master" -> "the REST query parameter's name, q, is the argument's",
    "geo_when: argument q only on next" -> "the REST query parameter's name, q, is the argument's",
    "geo_when: argument tags only on master" -> "the REST query parameter's name, tag (repeated), is the argument's",
    "geo_when: argument tag only on next" -> "the REST query parameter's name, tag (repeated), is the argument's",
    "geo_when: argument authors only on master" -> "the REST query parameter's name, author (repeated), is the argument's",
    "geo_when: argument author only on next" -> "the REST query parameter's name, author (repeated), is the argument's",
    "geo_when: argument places only on master" -> "the REST query parameter's name, place (repeated), is the argument's",
    "geo_when: argument place only on next" -> "the REST query parameter's name, place (repeated), is the argument's",
    "geo_when: argument topics only on master" -> "the REST query parameter's name, topic (repeated), is the argument's",
    "geo_when: argument topic only on next" -> "the REST query parameter's name, topic (repeated), is the argument's",
    "facets: argument query only on master" -> "the REST query parameter's name, q, is the argument's",
    "facets: argument q only on next" -> "the REST query parameter's name, q, is the argument's",
    "facets: argument tags only on master" -> "the REST query parameter's name, tag (repeated), is the argument's",
    "facets: argument tag only on next" -> "the REST query parameter's name, tag (repeated), is the argument's",
    "facets: argument authors only on master" -> "the REST query parameter's name, author (repeated), is the argument's",
    "facets: argument author only on next" -> "the REST query parameter's name, author (repeated), is the argument's",
    "facets: argument places only on master" -> "the REST query parameter's name, place (repeated), is the argument's",
    "facets: argument place only on next" -> "the REST query parameter's name, place (repeated), is the argument's",
    "facets: argument topics only on master" -> "the REST query parameter's name, topic (repeated), is the argument's",
    "facets: argument topic only on next" -> "the REST query parameter's name, topic (repeated), is the argument's",
    "facets: argument sort only on next" -> "the tool takes the REST filter whole, as master's /api/facets did",
    "facets: argument offset only on next" -> "the tool takes the REST filter whole, as master's /api/facets did",
    "facets: argument title only on next" -> "the tool takes the REST filter whole, as master's /api/facets did",
    "histogram: argument query only on master" -> "the REST query parameter's name, q, is the argument's",
    "histogram: argument q only on next" -> "the REST query parameter's name, q, is the argument's",
    "histogram: argument tags only on master" -> "the REST query parameter's name, tag (repeated), is the argument's",
    "histogram: argument tag only on next" -> "the REST query parameter's name, tag (repeated), is the argument's",
    "histogram: argument authors only on master" ->
      "the REST query parameter's name, author (repeated), is the argument's",
    "histogram: argument author only on next" -> "the REST query parameter's name, author (repeated), is the argument's",
    "histogram: argument places only on master" -> "the REST query parameter's name, place (repeated), is the argument's",
    "histogram: argument place only on next" -> "the REST query parameter's name, place (repeated), is the argument's",
    "histogram: argument topics only on master" -> "the REST query parameter's name, topic (repeated), is the argument's",
    "histogram: argument topic only on next" -> "the REST query parameter's name, topic (repeated), is the argument's",
    "histogram: argument periodStart only on master" -> "a deprecated alias of from, dropped",
    "histogram: argument periodEnd only on master" -> "a deprecated alias of to, dropped",
    "histogram: argument region only on master" -> "a deprecated alias of a place entry, dropped",
    "histogram: argument offset only on next" -> "the tool takes master's /api/aggregate parameters whole",
    "histogram: argument title only on next" -> "the tool takes master's /api/aggregate parameters whole",
    "histogram: argument by only on next" -> "the tool takes master's /api/aggregate parameters whole",
    "histogram: argument depth only on next" -> "the tool takes master's /api/aggregate parameters whole",
    "histogram: argument asOf only on next" -> "the tool takes master's /api/aggregate parameters whole",
    "histogram: argument samples only on next" -> "the tool takes master's /api/aggregate parameters whole",
    "histogram: argument size only on next" -> "the tool takes master's /api/aggregate parameters whole",
    "geo_when: argument periodStart only on master" -> "a deprecated alias of from, dropped",
    "geo_when: argument periodEnd only on master" -> "a deprecated alias of to, dropped",
    "geo_when: argument title only on next" -> "master's REST feed read title too; the tool takes the feed's parameters",
    "query: argument sql only on master" -> statementBody,
    "query: sql required only on master" -> statementBody,
    "query: argument body only on next" -> statementBody,
    "query: body required only on next" -> statementBody,
    "geo_when: argument sort only on next" ->
      "the feed's parameters are search's; the findings come earliest first whatever the sort, as on master's REST",
    "plugins: only next offers it" -> "S6 exposes registered plugin kinds through the shared plugins operation",
    "acquire_list: only next offers it" -> "A4 adds this operation; the frozen M2 master contract contains no acquisition tools",
    "list_articles: only next offers it" ->
      "M5 R2 adds this operation; the frozen M2 master contract contains no research tools",
    "get_article: only next offers it" ->
      "M5 R2 adds this operation; the frozen M2 master contract contains no research tools",
    "export_article: only next offers it" ->
      "M5 R14 adds this operation; the frozen M2 master contract contains no research tools",
    "acquire_recheck: only next offers it" -> "A4 adds manual legal rechecks; the frozen M2 master contract contains no acquisition tools",
    "candidates_sweep: only next offers it" -> "A4 adds candidate sweeps; the frozen M2 master contract contains no acquisition tools",
    "article_coverage: only next offers it" ->
      "M5 R3 adds this operation; the frozen M2 master contract contains no research tools",
    "put_article: only next offers it" ->
      "M5 R6 adds this operation; the frozen M2 master contract contains no research tools",
    "patch_article: only next offers it" ->
      "M5 R7 adds this operation; the frozen M2 master contract contains no research tools",
    "article_versions: only next offers it" ->
      "M5 R8 adds this operation; the frozen M2 master contract contains no research tools",
    "article_version: only next offers it" ->
      "M5 R8 adds this operation; the frozen M2 master contract contains no research tools",
    "check_edits: only next offers it" ->
      "M5 R11 adds this operation; the frozen M2 master contract contains no research tools",
    "article_review: only next offers it" ->
      "M5 R10b adds this operation; the frozen M2 master contract contains no research tools",
    "acquire_add: only next offers it" -> "A4 adds this operation; the frozen M2 master contract contains no acquisition tools",
    "candidates: only next offers it" -> "A4 adds this operation; the frozen M2 master contract contains no acquisition tools",
    "candidates_mark: only next offers it" -> "A4 adds this operation; the frozen M2 master contract contains no acquisition tools",
    "candidate_watches: only next offers it" -> "A4 adds this operation; the frozen M2 master contract contains no acquisition tools",
    "research_state: only next offers it" -> "A4 adds this operation; the frozen M2 master contract contains no acquisition tools",
    "acquire_why: only next offers it" -> "A4 adds this operation; the frozen M2 master contract contains no acquisition tools",
    "discover: only next offers it" -> "A1 adds this operation; the frozen M2 master contract contains no acquisition tools",
    "work_meta: only next offers it" -> "A1 adds this operation; the frozen M2 master contract contains no acquisition tools",
    "wikirefs: only next offers it" -> "A1 adds this operation; the frozen M2 master contract contains no acquisition tools",
    "refs: only next offers it" -> "A1 adds this operation; the frozen M2 master contract contains no acquisition tools",
    "followups: only next offers it" -> "A1 adds this operation; the frozen M2 master contract contains no acquisition tools",
    "assess: only next offers it" -> "A1 adds this operation; the frozen M2 master contract contains no acquisition tools",
    "retractions: only next offers it" -> "A1 adds this operation; the frozen M2 master contract contains no acquisition tools",
    "update_retractions: only next offers it" ->
      "A1 adds this operation; the frozen M2 master contract contains no acquisition tools",
    "goals: only next offers it" ->
      ("M9 S2 restores master's goals tool, absent from this frozen M2 excerpt; without slug it lists, as master's did " +
        "(migration.md §6)"),
    "goal: only next offers it" -> "master's goals tool with slug, one goal's record (GET /api/goals/{slug}) (M9 S2)",
    "goal_view: only next offers it" ->
      "master's goals tool with slug showed the goal's view (GET /api/goals/{slug}/view), now a tool of its own (M9 S2)",
    "put_goal: only next offers it" -> "M9 S2 restores master's put_goal; the REST body is the argument body",
    "patch_goal: only next offers it" -> "M9 S2 restores master's patch_goal; the REST body is the argument body",
    "goal_links: only next offers it" ->
      "M9 S2 restores master's goal_links for adding a link (POST /api/goals/{slug}/links, body)",
    "goal_unlink: only next offers it" ->
      "master's goal_links with remove: true, now a tool of its own (DELETE /api/goals/{slug}/links) (M9 S2)",
    "queue_list: only next offers it" ->
      ("master's queue tool with action list, now a tool of its own (GET /api/queue/{list}); the frozen M2 excerpt " +
        "lists no queue tool (M9 S2)"),
    "queue_add: only next offers it" ->
      "master's queue tool with action add, now a tool of its own (POST /api/queue/{list}) (M9 S2)",
    "queue_patch: only next offers it" ->
      ("master's queue tool with action done, now a tool of its own that changes any field " +
        "(PATCH /api/queue/items/{id}); it replaces A4's acquire_edit (M9 S2)"),
    "queue_delete: only next offers it" ->
      "master offered no MCP removal; DELETE /api/queue/items/{id}, replacing A4's acquire_remove (M9 S2)",
    "agent_state_list: only next offers it" ->
      "master's agent_state tool without key, now a tool of its own (GET /api/agent-state) (M9 S2)",
    "start_run: only next offers it" ->
      "M9 S7 restores master's start_run, absent from this frozen M2 excerpt; the typed request is body",
    "run_status: only next offers it" ->
      "M9 S7 restores master's combined run_status read, absent from this frozen M2 excerpt; the typed query is body",
    "agent_state: only next offers it" ->
      "M9 S2 restores master's agent_state, absent from this frozen M2 excerpt; with key it shows one entry",
    "put_agent_state: only next offers it" ->
      "master's agent_state tool with key and value, now a tool of its own (PUT /api/agent-state/{key}) (M9 S2)",
    "delete_agent_state: only next offers it" ->
      "M9 S2 restores master's delete_agent_state, absent from this frozen M2 excerpt",
    "managers: only next offers it" ->
      "master's manager tool without an id, now a tool of its own (GET /api/agents/managers) (M9 S11)",
    "manager: only next offers it" ->
      "master's manager tool with an id, absent from this frozen M2 excerpt; one manager's detail (M9 S11)",
    "manager_create: only next offers it" -> "master's manager tool with action new, a tool of its own (M9 S11)",
    "manager_update: only next offers it" -> "master's manager tool with action config/cron, one tool (M9 S11)",
    "manager_pause: only next offers it" -> "master's manager tool with action pause (M9 S11)",
    "manager_resume: only next offers it" -> "master's manager tool with action resume (M9 S11)",
    "manager_stop: only next offers it" -> "master's manager tool with action stop (M9 S11)",
    "manager_items: only next offers it" -> "master's manager tool with action items (M9 S11)",
    "manager_enqueue: only next offers it" -> "master's manager tool with action enqueue (M9 S11)",
    "manager_item: only next offers it" ->
      "master's manager tool with action hold/release/skip/reopen/priority, one tool (M9 S11)",
    "manager_hints: only next offers it" -> "master's manager tool listing hints (M9 S11)",
    "manager_hint: only next offers it" -> "master's manager tool with action hint (M9 S11)",
    "manager_unhint: only next offers it" -> "master's hint retirement, now on MCP too (M9 S11)",
    "manager_events: only next offers it" -> "master's manager tool with action events (M9 S11)",
    "enqueue: only next offers it" -> "master's POST /api/agents/enqueue, now an MCP tool too (M9 S11)",
    "goal_schedules: only next offers it" ->
      "master's goal_schedule tool listing, absent from this frozen M2 excerpt (M9 S11)",
    "goal_schedule: only next offers it" ->
      "master's goal_schedule tool setting a schedule, absent from this frozen M2 excerpt (M9 S11)",
    "goal_unschedule: only next offers it" -> "master's goal_schedule tool with remove, a tool of its own (M9 S11)",
    "goal_area: only next offers it" -> "master's POST /api/goals/areas, now an MCP tool too (M9 S11)",
    "scheduler: only next offers it" ->
      "master's scheduler tool with status or queue, absent from this frozen M2 excerpt (M9 S12)",
    "scheduler_strategy: only next offers it" -> "master's scheduler tool with action strategy (M9 S12)",
    "scheduler_why: only next offers it" -> "master's scheduler tool with action why (M9 S12)",
    "stalls: only next offers it" -> "master's scheduler tool with action stalls (M9 S12)",
    "focus: only next offers it" -> "master's manager tool with action focus (M9 S12)",
    "focus_set: only next offers it" -> "master's manager tool with action focus and a pin, priority or max (M9 S12)",
    "schedule: only next offers it" -> "#129: what runs next per goal, with the crons' next firings and the last pass",
    "autopilot: only next offers it" -> "master's manager tool with action autopilot, its status (M9 S13)",
    "autopilot_mode: only next offers it" -> "master's manager tool with actions mode and drain (M9 S13)",
    "repair_acquire: only next offers it" -> "master's manager tool with action repair-acquire (M9 S13)",
    "agent_models: only next offers it" ->
      "M9 S6 restores master's agent_models (GET /api/agents/models), absent from this frozen M2 excerpt",
    "set_agent_models: only next offers it" ->
      "M9 S6 restores master's set_agent_models (PUT /api/agents/models/{role}), absent from this frozen M2 excerpt",
    "agent_doctor: only next offers it" ->
      "M9 S6 serves master's doctor (agent_models doctor: true, GET /api/agents/doctor) as its own tool",
    "agent_probe: only next offers it" ->
      "M9 S6 serves master's probe (POST /api/agents/probe) on MCP too, by the owner's decision of 2026-12-20",
    "agent_providers: only next offers it" -> "#116: which AI providers are on and which model each role would run",
    "agent_provider_switch: only next offers it" -> "#116: switch an AI provider on or off without a restart",
    "ping: only master offers it" -> "liveness is the tool health, the same operation as GET /api/health",
    "config: only master offers it" ->
      ("master's one tool with an action is four operations: settings (get), settings_write (set, unset), " +
        "config_reload (reload), server_restart (restart); next's operation config is the page's values, REST and CLI"),
    "settings: only next offers it" -> "master's config get",
    "settings_write: only next offers it" -> "master's config set and unset, as the write's JSON body",
    "config_reload: only next offers it" -> "master's config reload",
    "server_restart: only next offers it" -> "master's config restart",
    "version: only next offers it" -> "every operation offered on REST is a tool unless it declares otherwise",
    "health: only next offers it" -> "every operation offered on REST is a tool unless it declares otherwise",
    "session: only next offers it" -> "who the agent acts as and what it may call (G69-G71)",
    "about: only next offers it" -> "every operation offered on REST is a tool unless it declares otherwise",
    "note: only next offers it" -> "master's notes with id: one note is an operation of its own (GET /api/notes/{id})",
    "bookmarks: argument query only on master" -> "the REST query parameter's name, q, is the argument's",
    "bookmarks: argument q only on next" -> "the REST query parameter's name, q, is the argument's",
    "notes: argument query only on master" -> "the REST query parameter's name, q, is the argument's",
    "notes: argument q only on next" -> "the REST query parameter's name, q, is the argument's",
    "notes: argument item only on master" -> "the REST query parameter id is the item's key (master's item); beware: master's id was one note's, now the tool note",
    "passages: argument query only on master" -> "the REST query parameter's name, q, is the argument's",
    "passages: argument q only on next" -> "the REST query parameter's name, q, is the argument's",
    "passages: q required only on next" -> "the REST query parameter's name, q, is the argument's",
    "passages: query required only on master" -> "the REST query parameter's name, q, is the argument's",
    "neighbors: argument kinds only on master" -> "the REST query parameter's name, kind (repeated), is the argument's",
    "neighbors: argument kind only on next" -> "the REST query parameter's name, kind (repeated), is the argument's",
    "put_source: argument source only on master" -> body,
    "put_source: source required only on master" -> body,
    "put_source: argument body only on next" -> body,
    "put_source: body required only on next" -> body,
    "put_source: argument createdBy only on master" -> attribution,
    "patch_source: argument patch only on master" -> body,
    "patch_source: patch required only on master" -> body,
    "patch_source: argument body only on next" -> body,
    "patch_source: body required only on next" -> body,
    "patch_source: argument createdBy only on master" -> attribution,
    "rename_source: only next offers it" ->
      ("master's tool took citekey, newCitekey and createdBy; the snapshot holds the tools ported in M1-M3 only, and " +
        "next's takes citekey and the JSON body {newCitekey}, as put_source and patch_source do (migration.md §6)"),
    "periods: argument query only on master" -> "the REST query parameter's name, q, is the argument's",
    "periods: argument q only on next" -> "the REST query parameter's name, q, is the argument's",
    "periods: argument id only on master" -> "one period by id is the tool period",
    "period: only next offers it" -> "one period by id: master's periods tool with id, now the operation of its own (GET /api/periods/{id})",
    "places: argument query only on master" -> "the REST query parameter's name, q, is the argument's",
    "places: argument name only on master" -> "master's name was an alias of query; next's search takes q only",
    "places: argument id only on master" -> "one place by id is the tool place",
    "places: argument q only on next" -> "the REST query parameter's name, q, is the argument's",
    "place: only next offers it" ->
      "one place by id: master's places tool with id, now the operation of its own (GET /api/places/{id})",
    "places_geo: only next offers it" -> "the map's shapes as GeoJSON (GET /api/places/geo), an operation of its own",
    "place_children: only next offers it" -> "the places directly under one (GET /api/places/{id}/children), an operation of its own",
    "place_tree: only next offers it" -> "one place's descendants as a tree (GET /api/places/{id}/tree), an operation of its own",
    "place_footprints: only next offers it" -> "the dated footprints of one place (GET /api/places/{id}/footprints), an operation of its own",
    "place_links: only next offers it" -> "the external links of one place (GET /api/places/{id}/links), an operation of its own",
    "place_names: argument placeId only on master" -> "the REST query parameter place is the place's id (master's placeId)",
    "place_names: argument place only on next" -> "the REST query parameter place is the place's id (master's placeId)",
    "place_names: argument name only on master" -> "adding a name is the tool place_name_add, on REST, MCP and the CLI",
    "place_names: argument lang only on master" -> "place_name_add takes the lang in its JSON body",
    "events: only next offers it" ->
      "the events list (GET /api/events), an operation of its own on REST, MCP and the CLI (S8)",
    "event: only next offers it" -> "one event by id (GET /api/events/{id}), an operation of its own (S8)",
    "event_corrections: only next offers it" ->
      "the corrections made by hand over catalogue events (GET /api/events/corrections) (S8)",
    "attestations: only next offers it" ->
      ("master's one attestations tool (search/add/rm) is next's attestations list (GET /api/attestations) with " +
        "put_attestation and delete_attestation as writes of their own on REST, MCP and the CLI; the snapshot holds " +
        "the tools ported in M1-M3 only (S10)"),
    "event_links: only next offers it" ->
      ("master's event_links tool took the event id and kind/recompute/confirm/reject/createdBy; the snapshot holds " +
        "the tools ported in M1-M3 only, and next's takes the id for GET /api/events/links or GET /api/events/{id}/links, " +
        "with the confirm/reject/recompute write as the tool event_links_apply (S9, S10)"),
    "event_links_apply: only next offers it" ->
      ("master's event_links tool with confirm/reject/recompute; next serves the write as its own operation " +
        "(POST /api/events/{id}/links) on REST, MCP and the CLI, its body {recompute, confirm, reject} (S9)"),
    "patch_event: only next offers it" ->
      ("master's patch_event took the fields flat; the snapshot holds the tools ported in M1-M3 only, and next's tool is " +
        "the projection of PATCH /api/events/{id}: the id and the patch as body, lat/lon, scale auto and wikidata \"\" in it (S9)"),
    "put_attestation: only next offers it" ->
      ("master's attestations tool with add; the snapshot holds the tools ported in M1-M3 only, and next serves the write " +
        "as its own operation (POST /api/attestations) on REST, MCP and the CLI (S10)"),
    "delete_attestation: only next offers it" ->
      ("master's attestations tool with rm; the snapshot holds the tools ported in M1-M3 only, and next serves the write " +
        "as its own operation (DELETE /api/attestations/{id}) on REST, MCP and the CLI (S10)"),
    "place_names: argument remove only on master" -> "removing a hand-added name is the tool place_name_remove",
    "place_name_add: only next offers it" ->
      "master's place_names tool with name added a name; next serves the write as its own operation on REST, MCP and the CLI",
    "place_name_remove: only next offers it" ->
      "master's place_names tool with remove deleted a name; next serves the write as its own operation on REST, MCP and the CLI",
    "place_override: argument body only on next" -> "the write's fields are one JSON body argument, body",
    "place_override: argument id only on next" -> "the place's id is the path capture argument id (master's placeId)",
    "place_override: body required only on next" -> "the body is required",
    "place_override: id required only on next" -> "the id is required",
    "place_override: argument createdBy only on master" -> "the creator is the authenticated principal (G69), not a tool argument",
    "place_override: argument kind only on master" -> "kind is in the write's body",
    "place_override: argument mergeInto only on master" ->
      "master's tool also merged; next serves place_merge on REST and the CLI only",
    "place_override: argument periodEnd only on master" -> "periodEnd is in the write's body",
    "place_override: argument periodStart only on master" -> "periodStart is in the write's body",
    "place_override: argument placeId only on master" -> "master's placeId is next's id",
    "place_override: argument pointLat only on master" -> "pointLat is in the write's body",
    "place_override: argument pointLon only on master" -> "pointLon is in the write's body",
    "place_override: argument reason only on master" -> "reason is in the write's body (required with a point)",
    "place_override: argument remove only on master" ->
      "master's tool also removed a place; next serves place_remove on REST and the CLI only",
    "place_override: argument reset only on master" -> "reset is in the write's body",
    "place_overrides: only next offers it" ->
      "the overrides listed read-only (GET /api/places/overrides); master's place_override also listed them",
    "add_place: argument body only on next" -> "the write's fields are one JSON body argument, body",
    "add_place: body required only on next" -> "the body is required",
    "add_place: argument createdBy only on master" -> "the creator is the authenticated principal (G69), not a tool argument",
    "add_place: argument id only on master" -> "the id is in the write's body (derived from the label when absent)",
    "add_place: argument kind only on master" -> "kind is in the write's body",
    "add_place: argument label only on master" -> "label is in the write's body",
    "add_place: argument lang only on master" -> "lang is in the write's body",
    "add_place: argument lat only on master" -> "lat is in the write's body",
    "add_place: argument lon only on master" -> "lon is in the write's body",
    "add_place: argument names only on master" -> "names are in the write's body",
    "add_place: argument periodEnd only on master" -> "periodEnd is in the write's body",
    "add_place: argument periodStart only on master" -> "periodStart is in the write's body",
    "add_place: argument source only on master" -> "source is in the write's body",
    "add_place: argument via only on master" -> "the creator is the authenticated principal (G69), not a tool argument",
    "add_place: kind required only on master" -> "master required the flat argument; next requires it inside the body",
    "add_place: label required only on master" -> "master required the flat argument; next requires it inside the body",
    "add_place: lat required only on master" -> "master required the flat argument; next requires it inside the body",
    "add_place: lon required only on master" -> "master required the flat argument; next requires it inside the body",
    "add_place: source required only on master" -> "master required the flat argument; next requires it inside the body",
    "places_sources: only next offers it" ->
      "the gazetteer's sources (GET /api/places/sources); the gazetteer's writes are REST/CLI only (S4)",
    "job: only next offers it" ->
      "one background job by id (GET /api/jobs/{id}), an operation of its own; the gazetteer's writes that run as jobs are REST/CLI only (S4)",
    "jobs: only next offers it" ->
      "the paged job list (GET /api/jobs, histmersion jobs) by kind and status with a keyset cursor, an operation of its own; the frozen contract predates master's job tools",
    "job_pause: only next offers it" -> "request a cooperative pause through the same job controller as REST and the CLI (S5b)",
    "log: only next offers it" ->
      "util.log (M1) ports master's structured log tool; the frozen contract predates it (master's row 21 came later)",
    "job_resume: only next offers it" -> "resume an acknowledged pause through the same job controller as REST and the CLI (S5b)",
    "job_cancel: only next offers it" -> "cancel through the same job controller as REST and the CLI (S5b)",
    "data_credits: only next offers it" ->
      "the original client's dataset-credit table is supplied by the server's configured read operation on REST, MCP and the CLI (ADR 0064)",
    "lint: only next offers it" ->
      "master's corpus lint tool (OpsTools) runs every owner's registered rules through the global check service, with its rules, fix, article and source arguments; the frozen contract's subset predates it, and the text subject remains S11's",
    "data_storage: only next offers it" ->
      "the registered basemap file-store report is an authorized data operation on REST, MCP and the CLI; the whole About storage view remains separate (ADR 0065)"
  )

  private def body: String =
    "the registry carries an operation's JSON body as the argument body (M1's MCP projection); master named it " +
      "source or patch: an agent's call changes (migration.md §6)"

  private def attribution: String = "an agent's attribution arrives with automation's runs (M9)"

  def reworded: Map[String, String] = Map(
    "facets" -> "the inputs are the REST parameters",
    "histogram" -> "the inputs are the REST parameters",
    "search" -> "the inputs are the REST parameters",
    "geo_when" -> "the inputs are the REST parameters",
    "neighbors" -> "master's description named two sections, Sources and Topics, its answer never had",
    "patch_source" -> "a patch now clears the regions and the period with null, which master could not"
  )
