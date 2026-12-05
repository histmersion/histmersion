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

  test("tools/list differs from master's for the instance, settings, personal and library tools only where named"):
    assertEquals(differences(master = tools(master), next = tools(listed)).sorted, differs.keys.toVector.sorted)

  test("a tool master offered opens with master's description, up to its first dash, unless named as reworded"):
    val before = descriptions(master)
    val after = descriptions(listed)
    val common = before.keys.filter(after.contains).toVector.sorted
    assertEquals(
      common,
      Vector(
        "bookmarks",
        "contradictions",
        "facets",
        "geo_when",
        "get_source",
        "graph",
        "histogram",
        "neighbors",
        "notes",
        "passages",
        "query",
        "schema",
        "search"
      )
    )
    common.filterNot(reworded.contains).foreach { name =>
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

  private def statementBody: String =
    "the tool's argument is POST /api/query's JSON body, {\"sql\": …}, as every JSON body is the argument body"

  private def grouping: String =
    "grouping by time or region is the histogram tool's by, depth, asOf and samples: one operation per endpoint"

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
    "passages: argument query only on master" -> "the REST query parameter's name, q, is the argument's",
    "passages: argument q only on next" -> "the REST query parameter's name, q, is the argument's",
    "passages: q required only on next" -> "the REST query parameter's name, q, is the argument's",
    "passages: query required only on master" -> "the REST query parameter's name, q, is the argument's",
    "neighbors: argument kinds only on master" -> "the REST query parameter's name, kind (repeated), is the argument's",
    "neighbors: argument kind only on next" -> "the REST query parameter's name, kind (repeated), is the argument's",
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
    "search: argument groupBy only on master" -> grouping,
    "search: argument depth only on master" -> grouping,
    "search: argument asOf only on master" -> grouping,
    "search: argument samples only on master" -> grouping,
    "search: argument verbose only on master" -> "the brief listing reads the input asked: the renderer's input (#335)",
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
      "the feed's parameters are search's; the findings come earliest first whatever the sort, as on master's REST"
  )

  def reworded: Map[String, String] = Map(
    "neighbors" -> "master's description named two sections, Sources and Topics, its answer never had",
    "search" ->
      "the arguments are the REST query parameters (q, tag, author, place, topic), named as such; grouping is histogram's",
    "geo_when" -> "the arguments are the REST query parameters, named as such; region is one more place, not deprecated",
    "histogram" -> (
      "the arguments are /api/aggregate's query parameters (q, tag, author, place, topic), named as such; it groups " +
        "by region too, as master's search did"
    )
  )
