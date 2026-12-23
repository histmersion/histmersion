package com.histmersion
package plugins.aihttp

import plugin.api.{AiFailure, AiMessage, AiTool, AiTurn, Json, Registry}

import munit.FunSuite

final class ProviderRequestsSuite extends FunSuite:
  import ProviderRequestsSuite.*

  private val kit = AiKit(getClass.getClassLoader)

  private def parsed(text: String): Json = Json.parse(text).getOrElse(fail(s"not JSON: $text"))

  private def at(json: Json, path: String*): Json =
    path.foldLeft(json)((node, step) =>
      step.toIntOption match
        case Some(index) => node.asArray.flatMap(_.lift(index)).getOrElse(fail(s"no $step in ${node.render}"))
        case None        => node.asObject.flatMap(_(step)).getOrElse(fail(s"no $step in ${node.render}"))
    )

  private def optional(json: Json, name: String): Option[Json] = json.asObject.flatMap(_(name))
  private def text(json: Json, path: String*): String =
    at(json, path*).asString.getOrElse(fail(s"not text: ${json.render}"))
  private def keys(json: Json): Set[String] = json.asObject.fold(Set.empty[String])(_.fields.map(_._1).toSet)
  private def list(json: Json, path: String*): Vector[Json] =
    at(json, path*).asArray.getOrElse(fail(s"not a list: ${json.render}"))

  private def canonical(json: Json): String =
    json.asArray match
      case Some(values) => values.map(canonical).mkString("[", ",", "]")
      case None         =>
        json.asObject.fold(json.render)(fields =>
          fields.fields
            .sortBy(_._1)
            .map((key, value) => s"${Json.string(key).render}:${canonical(value)}")
            .mkString("{", ",", "}")
        )

  private def objects(json: Json): Vector[Vector[(String, Json)]] =
    json.asArray match
      case Some(values) => values.flatMap(objects)
      case None         =>
        json.asObject.fold(Vector.empty[Vector[(String, Json)]])(fields =>
          fields.fields +: fields.fields.flatMap((_, value) => objects(value))
        )

  private def propertied(json: Json): Vector[Vector[(String, Json)]] =
    objects(json).filter(fields =>
      fields.exists((key, value) => key == "type" && value.asString.contains("object")) &&
        fields.exists((key, value) => key == "properties" && value.asObject.isDefined)
    )

  private def closedEverywhere(schema: Json): Boolean =
    propertied(schema).forall(
      _.exists((key, value) => key == "additionalProperties" && value.asBoolean.contains(false))
    )

  private def requiredEverywhere(schema: Json): Boolean =
    propertied(schema).forall { fields =>
      val named = fields.collectFirst { case ("properties", value) => keys(value) }.getOrElse(Set.empty)
      val required = fields.collectFirst { case ("required", value) =>
        value.asArray.fold(Set.empty[String])(_.flatMap(_.asString).toSet)
      }
      required.contains(named)
    }

  private def header(seen: AiKit.Seen, name: String): Option[String] =
    seen.headers.collectFirst { case (key, value) if key.equalsIgnoreCase(name) => value }

  private def first(plugin: String, provider: String, extra: String, request: AiTurn.Request): AiKit.Seen =
    val upstream =
      AiKit.Upstream.start(AiKit.Answer(500, """{"type":"error","error":{"type":"api_error","message":"x"}}"""))
    try
      val outcome = kit.run(
        plugin = plugin,
        host = AiKit.providers(upstream.port, keyed = true, extra.replace("PORT", upstream.port.toString)),
        mode = kit.live
      )(_.turn(Registry.Id.of(provider), request))
      assert(outcome.isRight, outcome.toString)
      assertEquals(upstream.requests.size, 1)
      upstream.requests.headOption.getOrElse(fail("nothing sent"))
    finally upstream.stop()

  private def assertAnthropic(seen: AiKit.Seen, request: AiTurn.Request): Unit =
    assertEquals((seen.method, seen.path), ("POST", "/anthropic/v1/messages"))
    assertEquals(header(seen, "anthropic-version"), Some("2023-06-01"))
    assertEquals(header(seen, "x-api-key"), Some("k-test"))
    assertEquals(header(seen, "content-type"), Some("application/json"))
    val body = parsed(seen.body)
    assert(keys(body).subsetOf(anthropicFields), keys(body))
    assertEquals(text(body, "model"), request.model.plain)
    assertEquals(at(body, "max_tokens").asInt, Some(request.maxTokens.plain))
    assertEquals(text(body, "system"), request.system.plain)
    val messages = list(body, "messages")
    assertEquals(messages.map(text(_, "role")), Vector("user"))
    assertEquals(list(messages.head, "content").map(text(_, "type")), Vector("text"))
    assertEquals(text(messages.head, "content", "0", "text"), userText)
    val tools = optional(body, "tools").flatMap(_.asArray).getOrElse(Vector.empty)
    assertEquals(tools.map(text(_, "name")), request.tools.map(_.name.plain))
    tools.zip(request.tools).foreach { (sent, asked) =>
      assertEquals(keys(sent), Set("name", "description", "input_schema"))
      assertEquals(text(sent, "description"), asked.description.plain)
      assertEquals(text(sent, "input_schema", "type"), "object", sent.render)
      assert(optional(at(sent, "input_schema"), "properties").isDefined, sent.render)
    }
    request.answer match
      case None         => assertEquals(optional(body, "output_config"), None)
      case Some(answer) =>
        val format = at(body, "output_config", "format")
        assertEquals(text(format, "type"), "json_schema")
        val schema = at(format, "schema")
        assert(closedEverywhere(schema), schema.render)
        assertEquals(text(schema, "title"), text(parsed(answer.schema.plain), "title"))

  private def assertChat(seen: AiKit.Seen, request: AiTurn.Request, sent: Chat): Unit =
    assertEquals((seen.method, seen.path), ("POST", s"/${sent.provider}/v1/chat/completions"))
    assertEquals(header(seen, "authorization"), Some(s"Bearer ${sent.key}"))
    assertEquals(header(seen, "content-type"), Some("application/json"))
    val body = parsed(seen.body)
    assert(keys(body).subsetOf(chatFields), keys(body))
    assertEquals(text(body, "model"), request.model.plain)
    assertEquals(at(body, "max_completion_tokens").asInt, Some(request.maxTokens.plain))
    val messages = list(body, "messages")
    assertEquals(messages.map(text(_, "role")), Vector("system", "user"))
    assertEquals(messages.map(text(_, "content")), Vector(request.system.plain, userText))
    val tools = optional(body, "tools").flatMap(_.asArray).getOrElse(Vector.empty)
    assertEquals(tools.map(text(_, "type")), request.tools.map(_ => "function"))
    assertEquals(tools.map(text(_, "function", "name")), request.tools.map(_.name.plain))
    tools.zip(request.tools).foreach { (offered, asked) =>
      val function = at(offered, "function")
      assertEquals(text(function, "description"), asked.description.plain)
      val parameters = at(function, "parameters")
      if sent.strict then
        assertEquals(optional(function, "strict").flatMap(_.asBoolean), Some(true), function.render)
        assert(closedEverywhere(parameters), parameters.render)
        assert(requiredEverywhere(parameters), parameters.render)
      else
        assertEquals(optional(function, "strict"), None, function.render)
        assertEquals(canonical(parameters), canonical(parsed(asked.input.plain)))
    }
    request.answer match
      case None         => assertEquals(optional(body, "response_format"), None)
      case Some(answer) =>
        val format = at(body, "response_format")
        assertEquals(text(format, "type"), "json_schema")
        val described = at(format, "json_schema")
        assert(text(described, "name").matches("[a-zA-Z0-9_-]{1,64}"), described.render)
        assertEquals(optional(described, "strict").flatMap(_.asBoolean), Some(true))
        assertEquals(optional(described, "description").flatMap(_.asString), answer.description.map(_.plain))
        val schema = at(described, "schema")
        assert(closedEverywhere(schema), schema.render)
        assert(requiredEverywhere(schema), schema.render)

  private def request(model: String, offered: Vector[AiTool], answer: Option[AiTurn.Request.Answer]): AiTurn.Request =
    AiTurn.Request(
      AiTurn.Request.Model.of(model),
      AiTurn.Request.System("You are a careful research assistant. Answer with JSON only."),
      Vector(AiMessage.User(AiMessage.Text.of(userText))),
      offered,
      answer,
      AiTurn.Request.MaxTokens(16000),
      AiTurn.Request.Iteration(1),
      AiTurn.Request.MaxIterations(1)
    )

  test("the host's client adds its own User-Agent and accepted encodings to every provider's request"):
    val upstream = AiKit.Upstream.start(AiKit.Answer(500, "{}"))
    try
      val _ = kit.run(plugin = "ai-local", host = AiKit.providers(upstream.port, keyed = true, ""), mode = kit.live)(
        _.turn(Registry.Id("local"), request(model = "gpt-5", offered = Vector.empty, answer = None))
      )
      assertEquals(
        upstream.requests.flatMap(_.headers.filter(found => hostOwn(found._1))),
        Vector("Accept-encoding" -> "gzip, deflate", "User-agent" -> "histmersion-test")
      )
    finally upstream.stop()

  test("Anthropic: tools and a typed answer make a valid Messages request"):
    val asked = request(model = "claude-sonnet-4-5", offered = tools, answer = Some(classification))
    assertAnthropic(first(plugin = "ai-anthropic", provider = "anthropic", extra = "", request = asked), asked)

  test("Anthropic: no tools and an answer with a description, behind a base URL with a trailing slash"):
    val asked = request(model = "claude-sonnet-4-5", offered = Vector.empty, answer = Some(ping))
    val seen = first(
      plugin = "ai-anthropic",
      provider = "anthropic",
      extra = "histmersion.agents.providers.anthropic.base-url = \"http://127.0.0.1:PORT/anthropic/\"",
      request = asked
    )
    assertAnthropic(seen, asked)

  test("Anthropic: no answer schema sends no output configuration"):
    val asked = request(model = "claude-sonnet-4-5", offered = tools, answer = None)
    assertAnthropic(first(plugin = "ai-anthropic", provider = "anthropic", extra = "", request = asked), asked)

  test("OpenAI with strict tools: closed tool parameters and a strict typed answer"):
    val asked = request(model = "gpt-5", offered = tools, answer = Some(classification))
    val seen = first(plugin = "ai-openai", provider = "openai", extra = "", request = asked)
    assertChat(seen, asked, Chat(provider = "openai", key = "k-test", strict = true))

  test("OpenAI with strict tools off: the tools' own parameters and a described strict answer"):
    val asked = request(model = "gpt-5", offered = tools, answer = Some(ping))
    val seen = first(
      plugin = "ai-openai",
      provider = "openai",
      extra = "histmersion.agents.providers.openai.strict-tools = false",
      request = asked
    )
    assertChat(seen, asked, Chat(provider = "openai", key = "k-test", strict = false))

  test("a local server without a key gets a placeholder bearer, without an answer schema none"):
    val asked = request(model = "qwen3-coder", offered = tools, answer = None)
    val seen = first(plugin = "ai-local", provider = "local", extra = "", request = asked)
    assertChat(seen, asked, Chat(provider = "local", key = "none", strict = false))

  test("a local server with a key and strict tools, behind a base URL with a trailing slash"):
    val asked = request(model = "qwen3-coder", offered = tools, answer = Some(classification))
    val seen = first(
      plugin = "ai-local",
      provider = "local",
      extra = "histmersion.agents.providers.local { api-key = \"k-local\", strict-tools = true, " +
        "base-url = \"http://127.0.0.1:PORT/local/v1/\" }",
      request = asked
    )
    assertChat(seen, asked, Chat(provider = "local", key = "k-local", strict = true))

  test("a model without structured output is refused before anything is sent"):
    val upstream = AiKit.Upstream.start(AiKit.Answer(200, "{}"))
    try
      val outcome = kit.run(
        plugin = "ai-anthropic",
        host = AiKit.providers(upstream.port, keyed = true, ""),
        mode = kit.live
      )(_.turn(Registry.Id("anthropic"), request("claude-3-haiku-20240307", Vector.empty, Some(ping))))
      outcome match
        case Right(Right(Left(AiFailure.Unsupported(reason)))) =>
          assert(reason.plain.contains("claude-3-haiku-20240307"), reason.plain)
        case other => fail(other.toString)
      assertEquals(upstream.requests, Vector.empty)
    finally upstream.stop()

object ProviderRequestsSuite:
  final case class Chat(provider: String, key: String, strict: Boolean)

  def userText: String = "Classify the source.\n<source>Tin was essential for bronze.</source>"

  def anthropicFields: Set[String] = Set("model", "messages", "system", "max_tokens", "tools", "output_config")

  def chatFields: Set[String] = Set("model", "messages", "max_completion_tokens", "tools", "response_format")

  def hostOwn(header: String): Boolean = header == "User-agent" || header == "Accept-encoding"

  def tools: Vector[AiTool] = Vector(
    AiTool(
      AiTool.Name("search"),
      AiTool.Description("Search the corpus by its filters"),
      AiTool.InputSchema(
        """{"title":"AgentSearchInput","type":"object","properties":{"query":{"type":["string","null"]},"topics":{"type":"array","items":{"type":"string"}},"limit":{"type":["integer","null"]}}}"""
      )
    ),
    AiTool(
      AiTool.Name("facets"),
      AiTool.Description("The values of one field"),
      AiTool.InputSchema(
        """{"title":"AgentFacetsInput","properties":{"field":{"type":"string"},"prefix":{"type":"string"}},"required":["field"]}"""
      )
    )
  )

  def classification: AiTurn.Request.Answer = AiTurn.Request.Answer(
    AiTurn.Request.Answer.Schema(
      """{"title":"Classification","type":"object","required":["topics"],"properties":{"topics":{"type":"array","items":{"type":"string"}},"period":{"$ref":"#/$defs/StatedPeriod"}},"$defs":{"StatedPeriod":{"title":"StatedPeriod","type":"object","required":["start"],"properties":{"start":{"type":"integer"},"end":{"type":"integer"}}}}}"""
    ),
    None
  )

  def ping: AiTurn.Request.Answer = AiTurn.Request.Answer(
    AiTurn.Request.Answer.Schema(
      """{"title":"Ping","type":"object","required":["word"],"properties":{"word":{"type":"string"}}}"""
    ),
    Some(AiTurn.Request.Answer.Description("A one-word answer"))
  )
