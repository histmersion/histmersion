package com.histmersion
package server

import operations.registry.Mcp
import util.runtime.Scope
import util.settings.{Access, Roles}

import munit.FunSuite
import sttp.client4.{basicRequest, DefaultSyncBackend, UriContext}
import sttp.tapir.server.netty.sync.NettySyncServer

final class McpSuite extends FunSuite:
  private val reference =
    """histmersion {
      |  server {
      |    # The port.
      |    port = 8000
      |    port = ${?HISTMERSION_PORT}
      |  }
      |}
      |""".stripMargin

  private def loopback: Access.Network = Access.Written("127.0.0.0/8").network.getOrElse(fail("no network"))

  private def called(
      messages: Vector[String],
      trustedAs: Roles.Name,
      limits: Mcp.Limits = TestComposition.mcpLimits
  ): Vector[(Int, String)] =
    val composition = TestComposition(reference, Vector(loopback), trustedAs, mcpLimits = limits).composition
    val options = composition.options
    val served = composition.served.toList
    Scope.supervised {
      val server = NettySyncServer(options).host("127.0.0.1").port(0)
      val binding = summon[Scope].lending(server.addEndpoints(served).start())
      val backend = DefaultSyncBackend()
      try
        messages.map { message =>
          val answer = basicRequest
            .post(uri"http://127.0.0.1:${binding.port}/mcp")
            .header("Content-Type", "application/json")
            .header("Accept", "application/json, text/event-stream")
            .body(message)
            .send(backend)
          (answer.code.code, answer.body.fold(identity, identity))
        }
      finally backend.close()
    }

  private def call(tool: String, arguments: String): String =
    s"""{"jsonrpc":"2.0","id":2,"method":"tools/call","params":{"name":"$tool","arguments":$arguments}}"""

  private def listing: String = """{"jsonrpc":"2.0","id":1,"method":"tools/list"}"""

  test("tools/list offers every operation marked for MCP, in the catalogues' order, and nothing else"):
    val found = called(Vector(listing), TestComposition.owner)
    assertEquals(found(0)._1, 200, found(0)._2)
    val names = """"name":"([a-z_]+)"""".r.findAllMatchIn(found(0)._2).map(_.group(1)).toVector
    assertEquals(
      names,
      Vector(
        "version",
        "health",
        "session",
        "about",
        "plugins",
        "settings",
        "settings_write",
        "config_reload",
        "server_restart",
        "bookmarks",
        "notes",
        "note",
        "periods",
        "period",
        "places",
        "places_geo",
        "place_names",
        "place_overrides",
        "place",
        "place_children",
        "place_tree",
        "place_footprints",
        "place_links",
        "add_place",
        "place_name_add",
        "place_name_remove",
        "place_override",
        "place_merge",
        "place_remove",
        "place_rename",
        "events",
        "event_corrections",
        "event",
        "patch_event",
        "event_rename",
        "attestations",
        "put_attestation",
        "delete_attestation",
        "event_links",
        "event_links_apply",
        "places_sources",
        "event_catalogues",
        "jobs",
        "job",
        "job_pause",
        "job_resume",
        "job_cancel",
        "data_credits",
        "backup",
        "backup_status",
        "backups",
        "merge_plan",
        "merge_session",
        "merge_resolutions",
        "merges",
        "bundle_import",
        "merge_apply",
        "merge_apply_status",
        "vacuum",
        "maintenance_status",
        "data_storage",
        "lint",
        "queue_patch",
        "queue_delete",
        "queue_list",
        "queue_add",
        "goals",
        "goal_view",
        "goal_rename",
        "goal_links",
        "goal_unlink",
        "goal",
        "put_goal",
        "patch_goal",
        "agent_state_list",
        "agent_state",
        "put_agent_state",
        "delete_agent_state",
        "start_run",
        "run_status",
        "run_counts",
        "managers",
        "manager_create",
        "enqueue",
        "goal_schedules",
        "goal_area",
        "goal_schedule",
        "goal_unschedule",
        "manager_items",
        "manager_enqueue",
        "manager_item",
        "manager_hints",
        "manager_hint",
        "manager_unhint",
        "manager_events",
        "manager_pause",
        "manager_resume",
        "manager_stop",
        "manager",
        "manager_update",
        "scheduler",
        "scheduler_strategy",
        "scheduler_why",
        "stalls",
        "focus",
        "focus_set",
        "schedule",
        "autopilot",
        "autopilot_mode",
        "list_approvals",
        "decide_approval",
        "approval_digest",
        "decide_approvals",
        "activity",
        "agent_models",
        "set_agent_models",
        "agent_doctor",
        "agent_probe",
        "agent_providers",
        "agent_provider_switch",
        "get_source",
        "passages",
        "export_source",
        "neighbors",
        "graph",
        "contradictions",
        "put_source",
        "patch_source",
        "rename_source",
        "ingest",
        "search",
        "geo_when",
        "facets",
        "histogram",
        "query",
        "schema",
        "media",
        "media_facets",
        "media_geo",
        "get_media",
        "assets",
        "get_asset",
        "patch_asset",
        "media_covers",
        "media_covers_job",
        "media_providers",
        "media_import",
        "media_import_job",
        "asset_links",
        "create_asset_link",
        "delete_asset_link",
        "list_articles",
        "get_article",
        "put_article",
        "patch_article",
        "rename_article",
        "check_edits",
        "export_article",
        "article_coverage",
        "article_review",
        "article_versions",
        "article_version",
        "lint_text",
        "acquire_list",
        "acquire_add",
        "candidates",
        "candidates_mark",
        "candidate_watches",
        "research_state",
        "acquire_why",
        "acquire_recheck",
        "repair_acquire",
        "candidates_sweep",
        "discover",
        "work_meta",
        "wikirefs",
        "refs",
        "followups",
        "assess",
        "retractions",
        "update_retractions",
        "ingest_doi",
        "collection_list",
        "collection_info",
        "collection_search",
        "collection_import",
        "collection_link",
        "collection_push",
        "collection_update",
        "collection_set",
        "collection_gaps",
        "collection_sync",
        "calibre_gaps",
        "calibre_meta",
        "calibre_pushed",
        "archive_search",
        "archive_info",
        "archive_import",
        "collection_audit",
        "collection_update_all",
        "log"
      ),
      names.mkString(",")
    )

  test("every reference in a tool's input points into the input's own definitions"):
    val found = called(Vector(listing), TestComposition.owner)
    val references =
      """"\$ref":"([^"]*)"""".r.findAllMatchIn(found(0)._2).flatMap(found => Option(found.group(1))).toVector
    assert(references.nonEmpty, found(0)._2)
    assertEquals(references.filterNot(_.startsWith("#/$defs/")), Vector.empty)

  test("a tool answers with its operation's Markdown, through the same handler as REST"):
    val found = called(
      Vector(call(tool = "version", arguments = "{}"), call(tool = "session", arguments = "{}")),
      TestComposition.owner
    )
    assert(found(0)._2.contains("server Histmersion test"), found(0)._2)
    assert(!found(0)._2.contains(""""isError":true"""), found(0)._2)
    assert(found(1)._2.contains("acting as: local"), found(1)._2)

  test("a caller is offered only the tools its permissions allow; another is no tool of its"):
    val write = """{"body":{"changes":[{"key":"histmersion.server.port","value":"8001"}],"literalConsent":false,""" +
      """"reload":false}}"""
    val found = called(Vector(listing, call(tool = "settings_write", arguments = write)), TestComposition.reader)
    val names = """"name":"([a-z_]+)"""".r.findAllMatchIn(found(0)._2).flatMap(found => Option(found.group(1))).toVector
    assertEquals(
      names,
      Vector(
        "version",
        "health",
        "session",
        "about",
        "plugins",
        "settings",
        "periods",
        "period",
        "places",
        "places_geo",
        "place_names",
        "place_overrides",
        "place",
        "place_children",
        "place_tree",
        "place_footprints",
        "place_links",
        "events",
        "event_corrections",
        "event",
        "attestations",
        "event_links",
        "places_sources",
        "event_catalogues",
        "jobs",
        "job",
        "data_credits",
        "backup_status",
        "backups",
        "merge_plan",
        "merge_session",
        "merge_resolutions",
        "merges",
        "merge_apply_status",
        "maintenance_status",
        "data_storage",
        "lint",
        "agent_models",
        "agent_doctor",
        "agent_providers",
        "log"
      )
    )
    assertEquals(found(1)._1, 200, found(1)._2)
    assert(found(1)._2.contains("Unknown tool: settings_write"), found(1)._2)

  test("a refusal is the tool's error, with the problem's words"):
    val found = called(Vector(call(tool = "note", arguments = """{"id":"nothing"}""")), TestComposition.owner)
    assert(found(0)._2.contains(""""isError":true"""), found(0)._2)

  test("a write refuses an unknown key, naming it, the keys it takes and where a misplaced one belongs"):
    val found = called(
      Vector(
        call(tool = "patch_source", arguments = """{"citekey":"zq","body":{"summary":"s","status":"current"}}"""),
        call(tool = "patch_source", arguments = """{"citekey":"zq","body":{"metadata":{"stauts":"current"}}}"""),
        call(tool = "put_source", arguments = """{"citekey":"zq","body":{"title":"T","nope":1}}""")
      ),
      TestComposition.owner
    )
    val keys =
      "(one of: metadata, summary, body, notes, topics, regions, period, tags, findings, edges, ifUpdatedAt, createdBy, via)"
    assert(found(0)._2.contains(s"unknown key 'status' $keys"), found(0)._2)
    assert(found(0)._2.contains("'status' belongs under 'metadata' (metadata.status) (at /status)"), found(0)._2)
    assert(found(1)._2.contains("(at /metadata/stauts)"), found(1)._2)
    assert(found(1)._2.contains("metadata: unknown key 'stauts' (one of: title, authors, "), found(1)._2)
    assert(found(2)._2.contains("unknown key 'nope' (one of: title, authors, doi, "), found(2)._2)
    assert(found.forall(_._2.contains(""""isError":true""")), found.toString)

  test("a missing capture is named; a query argument reaches the operation"):
    val found = called(
      Vector(call(tool = "note", arguments = "{}"), call(tool = "bookmarks", arguments = """{"limit":"1"}""")),
      TestComposition.owner
    )
    assert(found(0)._2.contains("the argument id is missing"), found(0)._2)
    assert(found(0)._2.contains(""""isError":true"""), found(0)._2)
    assert(!found(1)._2.contains(""""isError":true"""), found(1)._2)

  test("an answer longer than the result cap is cut, and says how to read on"):
    val capped = Mcp.Limits(Mcp.ResultMaxChars(40), TestComposition.mcpLimits.arguments)
    val found = called(Vector(call(tool = "settings", arguments = "{}")), TestComposition.owner, capped)
    assertEquals(found(0)._1, 200, found(0)._2)
    assert(found(0)._2.contains(""""text":"#\n\n_…cut at 1 of """), found(0)._2)
    assert(found(0)._2.contains("characters — ask for less: the tool's own paging"), found(0)._2)

  test("arguments longer than the arguments cap are refused before the tool runs"):
    val capped = Mcp.Limits(TestComposition.mcpLimits.result, Mcp.ArgumentsMaxChars(10))
    val found = called(
      Vector(call(tool = "bookmarks", arguments = """{"limit":"1000000"}""")),
      TestComposition.owner,
      capped
    )
    assert(found(0)._2.contains("the arguments hold 19 characters, more than the server takes"), found(0)._2)
    assert(found(0)._2.contains("Invalid arguments"), found(0)._2)
