package com.histmersion.server

import com.github.plokhotnyuk.jsoniter_scala.core.readFromString
import com.histmersion.util.runtime.Scope
import com.histmersion.util.settings.Access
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
    "tools/list differs from master's for the instance, settings, personal, periods and places tools only where named"
  ):
    assertEquals(differences(master = tools(master), next = tools(listed)).sorted, differs.keys.toVector.sorted)

  test("a tool master offered opens with master's description, up to its first dash"):
    val before = descriptions(master)
    val after = descriptions(listed)
    val common = before.keys.filter(after.contains).toVector.sorted
    assertEquals(common, Vector("bookmarks", "notes", "periods", "place_names", "places"))
    common.filterNot(name => name == "periods" || name == "places").foreach { name =>
      val opening = before(name).takeWhile(_ != '—')
      assert(after(name).startsWith(opening), s"$name: ${after(name)}")
    }

object McpContractSuite:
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
    "place_names: argument name only on master" ->
      "read-only until the place writes (S3): next lists the names added by hand; master's tool also added a name (name, lang)",
    "place_names: argument lang only on master" -> "adding a name with its lang is a write, served in S3",
    "place_names: argument remove only on master" -> "removing a hand-added name is a write, served in S3",
    "place_override: only master offers it" -> "master's one override tool listed and wrote; the writes come in S3",
    "place_overrides: only next offers it" ->
      "the overrides listed read-only (GET /api/places/overrides); master's place_override also set, reset, merged and removed a place",
    "add_place: only master offers it" -> "adding a place is a write, served in S3"
  )
