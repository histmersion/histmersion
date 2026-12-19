package com.histmersion
package plugins.aihttp

import plugin.api.{AiFailure, AiMessage, AiTool, AiTurn, Json, Registry}

import munit.FunSuite

final class RecordedRequestsSuite extends FunSuite:
  private val kit = AiKit(getClass.getClassLoader)

  private val transcript: List[String] = kit.text("traffic.txt").linesIterator.toList

  private val titles: List[String] = transcript.filter(_.startsWith("## ")).map(_.stripPrefix("## "))

  private def lines(title: String): List[String] =
    transcript.dropWhile(_ != s"## $title").drop(1).takeWhile(!_.startsWith("## "))

  private def firstRequest(title: String): Option[List[String]] =
    val section = lines(title)
    Option.when(section.contains("request 1"))(
      section.dropWhile(_ != "request 1").drop(1).takeWhile(_.startsWith("  ")).filterNot(_.startsWith("  -> "))
    )

  private def body(block: List[String]): Json =
    block
      .collectFirst { case line if line.startsWith("  body: ") => line.stripPrefix("  body: ") }
      .flatMap(text => Json.parse(text).toOption)
      .getOrElse(fail("a recorded request without a body"))

  private def at(json: Json, path: String*): Json =
    path.foldLeft(json)((node, step) =>
      step.toIntOption match
        case Some(index) => node.asArray.flatMap(_.lift(index)).getOrElse(fail(s"no $step in ${node.render}"))
        case None        => node.asObject.flatMap(_(step)).getOrElse(fail(s"no $step in ${node.render}"))
    )

  private def optional(json: Json, name: String): Option[Json] = json.asObject.flatMap(_(name))

  private def unclosed(json: Json): Json =
    json.asArray match
      case Some(values) => Json.array(values.map(unclosed))
      case None         =>
        json.asObject.fold(json) { object_ =>
          val fields = object_.fields.map((key, value) => key -> unclosed(value))
          val appended =
            fields.lastOption.exists((key, value) => key == "additionalProperties" && value.asBoolean.contains(false))
          val typed = fields.exists((key, value) => key == "type" && value.asString.contains("object"))
          val shaped = fields.exists(_._1 == "properties")
          Json.obj(if appended && typed && shaped then fields.init else fields)
        }

  private val anthropicBodies: List[Json] =
    titles.filter(_.startsWith("anthropic")).flatMap(firstRequest(_).map(body))

  private val tools: Map[String, AiTool] =
    anthropicBodies
      .flatMap(json => optional(json, "tools").flatMap(_.asArray).getOrElse(Vector.empty))
      .map { tool =>
        val name = at(tool, "name").asString.getOrElse(fail("a tool without its name"))
        name -> AiTool(
          AiTool.Name.of(name),
          AiTool.Description.of(at(tool, "description").asString.getOrElse(fail("a tool without its description"))),
          AiTool.InputSchema.of(at(tool, "input_schema").render)
        )
      }
      .toMap

  private val schemas: Map[String, String] =
    anthropicBodies
      .flatMap(json => optional(json, "output_config").map(config => unclosed(at(config, "format", "schema"))))
      .map(schema => at(schema, "title").asString.getOrElse(fail("a schema without its title")) -> schema.render)
      .toMap

  private def asked(provider: String, json: Json): AiTurn.Request =
    def text(node: Json): String = node.asString.getOrElse(fail(s"not text: ${node.render}"))
    val anthropic = provider == "anthropic"
    val offered = optional(json, "tools")
      .flatMap(_.asArray)
      .getOrElse(Vector.empty)
      .map(tool => text(if anthropic then at(tool, "name") else at(tool, "function", "name")))
      .map(name => tools.getOrElse(name, fail(s"no tool $name")))
    val answer =
      if anthropic then optional(json, "output_config").map(config => at(config, "format", "schema"))
      else optional(json, "response_format").map(format => at(format, "json_schema"))
    val schema = answer.map(found => if anthropic then found else at(found, "schema"))
    val description = if anthropic then None else answer.flatMap(optional(_, "description")).map(text)
    AiTurn.Request(
      AiTurn.Request.Model.of(text(at(json, "model"))),
      AiTurn.Request.System.of(text(if anthropic then at(json, "system") else at(json, "messages", "0", "content"))),
      Vector(
        AiMessage.User(
          AiMessage.Text.of(
            text(if anthropic then at(json, "messages", "0", "content", "0", "text")
            else at(json, "messages", "1", "content"))
          )
        )
      ),
      offered,
      schema.map(found =>
        AiTurn.Request.Answer(
          AiTurn.Request.Answer.Schema.of(schemas.getOrElse(text(at(found, "title")), found.render)),
          description.map(AiTurn.Request.Answer.Description.of)
        )
      ),
      AiTurn.Request.MaxTokens.of(
        at(json, if anthropic then "max_tokens" else "max_completion_tokens").asInt.getOrElse(fail("no limit"))
      ),
      AiTurn.Request.Iteration.of(1),
      AiTurn.Request.MaxIterations.of(1)
    )

  private def provider(title: String): String = title.takeWhile(c => c != ':' && c != ' ')

  private def extra(title: String, port: Int): String =
    val name = provider(title)
    val path = if name == "anthropic" then "anthropic" else s"$name/v1"
    Vector(
      Option.when(title.contains("strict tools off"))("histmersion.agents.providers.openai.strict-tools = false"),
      Option.when(title.contains("a key and strict tools"))(
        "histmersion.agents.providers.local { api-key = \"k-local\", strict-tools = true }"
      ),
      Option.when(title.contains("trailing slash"))(
        s"""histmersion.agents.providers.$name.base-url = "http://127.0.0.1:$port/$path/""""
      )
    ).flatten.mkString("\n")

  private def sent(seen: AiKit.Seen, port: Int): List[String] =
    (s"  ${seen.method} ${seen.path}" :: seen.headers.toList
      .filterNot(header => hostOwn(header._1))
      .map((name, value) => s"  $name: $value") ::: List(s"  body: ${seen.body}"))
      .map(_.replace(s"127.0.0.1:$port", "127.0.0.1:<port>"))

  private def hostOwn(header: String): Boolean = header == "User-agent" || header == "Accept-encoding"

  test("the host's client adds its own User-Agent and accepted encodings to every provider's request"):
    val upstream = AiKit.Upstream.start(AiKit.Answer(500, "{}"))
    try
      val request = AiTurn.Request(
        AiTurn.Request.Model("gpt-5"),
        AiTurn.Request.System("s"),
        Vector(AiMessage.User(AiMessage.Text("u"))),
        Vector.empty,
        None,
        AiTurn.Request.MaxTokens(100),
        AiTurn.Request.Iteration(1),
        AiTurn.Request.MaxIterations(1)
      )
      val _ = kit.run(plugin = "ai-local", host = AiKit.providers(upstream.port, keyed = true, ""), mode = kit.live)(
        _.turn(Registry.Id("local"), request)
      )
      assertEquals(
        upstream.requests.flatMap(_.headers.filter(header => hostOwn(header._1))),
        Vector("Accept-encoding" -> "gzip, deflate", "User-agent" -> "histmersion-test")
      )
    finally upstream.stop()

  test("the transcript is master's, whole"):
    assertEquals(titles.size, 46)
    assertEquals(titles.flatMap(firstRequest).size, 37)
    assertEquals(tools.keySet, Set("search", "facets"))
    assertEquals(schemas.keySet, Set("Classification", "ProbeAnswer", "Ping"))

  titles.filter(firstRequest(_).isDefined).foreach { title =>
    val recorded = firstRequest(title).getOrElse(Nil)
    test(s"$title: the first request is master's, byte for byte but the host's own headers"):
      val upstream =
        AiKit.Upstream.start(AiKit.Answer(500, """{"type":"error","error":{"type":"api_error","message":"x"}}"""))
      try
        val name = provider(title)
        val outcome = kit.run(
          plugin = s"ai-$name",
          host = AiKit.providers(upstream.port, keyed = true, extra(title, upstream.port)),
          mode = kit.live
        )(_.turn(Registry.Id.of(name), asked(name, body(recorded))))
        assert(outcome.isRight, outcome.toString)
        assertEquals(upstream.requests.size, 1)
        assertEquals(
          sent(upstream.requests.head, upstream.port),
          recorded.filterNot(_.startsWith("  User-agent: "))
        )
      finally upstream.stop()
  }

  test("a model without structured output is refused before anything is sent, in master's words"):
    val upstream = AiKit.Upstream.start(AiKit.Answer(200, "{}"))
    try
      val probe = schemas("ProbeAnswer")
      val request = AiTurn.Request(
        AiTurn.Request.Model("claude-3-haiku-20240307"),
        AiTurn.Request.System("s"),
        Vector(AiMessage.User(AiMessage.Text("u"))),
        Vector.empty,
        Some(AiTurn.Request.Answer(AiTurn.Request.Answer.Schema.of(probe), None)),
        AiTurn.Request.MaxTokens(100),
        AiTurn.Request.Iteration(1),
        AiTurn.Request.MaxIterations(1)
      )
      val outcome = kit.run(
        plugin = "ai-anthropic",
        host = AiKit.providers(upstream.port, keyed = true, ""),
        mode = kit.live
      )(
        _.turn(Registry.Id("anthropic"), request)
      )
      val expected = titles
        .find(_.contains("without structured output"))
        .flatMap(lines(_).find(_.startsWith("engine: ")))
        .getOrElse(fail("no recorded refusal"))
      outcome match
        case Right(Right(Left(AiFailure.Unsupported(reason)))) => assert(expected.endsWith(reason.plain), reason.plain)
        case other                                             => fail(other.toString)
      assertEquals(upstream.requests, Vector.empty)
    finally upstream.stop()
