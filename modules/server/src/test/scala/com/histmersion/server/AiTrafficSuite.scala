package com.histmersion
package server

import config.plugins.PluginHostConfig
import config.settings.Layers
import domain.automation.agents.{AgentTool, ToolName}
import domain.automation.models.{
  Answer,
  JsonAnswer,
  Message,
  ModelClient,
  ModelClients,
  ModelRef,
  ModelTurn,
  ModelWording,
  PluginModelClients,
  ToolLoop
}
import domain.kernel.entity.IdSource
import domain.kernel.problem.{Problem, Problems}
import kernel.boundary.text.Show.shown
import plugin.api.{AiTurn, Json, Settings}
import util.http.{Client, Http}
import util.plugins.{PluginSet, ProviderCalled}
import util.plugins.guard.Guarded
import util.runtime.Live

import com.github.plokhotnyuk.jsoniter_scala.core.writeToString
import com.sun.net.httpserver.HttpServer
import hearth.kindlings.jsoniterjson.Json as Document
import hearth.kindlings.jsoniterjson.codec.JsonCodec
import munit.FunSuite

import java.net.{InetAddress, InetSocketAddress}
import java.security.MessageDigest
import java.time.Duration
import java.util.{HexFormat, Locale}
import java.util.concurrent.{CountDownLatch, TimeUnit}
import java.util.concurrent.atomic.AtomicReference

import scala.concurrent.duration.Duration as ScalaDuration
import scala.io.Source
import scala.jdk.CollectionConverters.*

final class AiTrafficSuite extends FunSuite:
  import AiTrafficSuite.*

  override val munitTimeout: ScalaDuration = ScalaDuration(5, "min")

  private val recorded: String =
    val source = Source.fromResource("traffic/ai.txt")
    try source.mkString
    finally source.close()

  private val lines: Vector[String] = recorded.linesIterator.toVector

  private def titles: Vector[String] = lines.filter(_.startsWith("## ")).map(_.stripPrefix("## "))

  private def section(title: String): Vector[String] =
    lines.dropWhile(_ != s"## $title").drop(1).takeWhile(!_.startsWith("## ")).filter(_.nonEmpty)

  private def bodies(title: String): Vector[Json] =
    section(title).collect {
      case line if line.startsWith("  body: ") => Json.parse(line.stripPrefix("  body: ")).getOrElse(fail(line))
    }

  private def at(json: Json, path: String*): Json =
    path.foldLeft(json)((node, step) =>
      step.toIntOption match
        case Some(index) => node.asArray.flatMap(_.lift(index)).getOrElse(fail(s"no $step"))
        case None        => node.asObject.flatMap(_(step)).getOrElse(fail(s"no $step"))
    )

  private def text(json: Json): String = json.asString.getOrElse(fail(json.render))

  private def written(raw: String): Settings.Text = Settings.Text.of(raw)

  private def unclosed(json: Json): Json =
    json.asArray match
      case Some(values) => Json.array(values.map(unclosed))
      case None         =>
        json.asObject.fold(json) { object_ =>
          val fields = object_.fields.map((key, value) => key -> unclosed(value))
          val closing = fields.lastOption.exists((key, value) =>
            key == "additionalProperties" && value.asBoolean.contains(false)
          ) && fields.exists((key, value) => key == "type" && value.asString.contains("object")) &&
            fields.exists(_._1 == "properties")
          Json.obj(if closing then fields.init else fields)
        }

  private val offered: Vector[ModelTurn.Offered] =
    at(bodies(titles.head).head, "tools").asArray.getOrElse(Vector.empty).map { tool =>
      ModelTurn.Offered(
        ToolName.lift.carried(written(text(at(tool, "name")))),
        AgentTool.Contribution.Description.lift.carried(written(text(at(tool, "description")))),
        AgentTool.Contribution.Schema.lift.carried(written(at(tool, "input_schema").render))
      )
    }

  private def closed(title: String): Answer.Schema =
    Answer.Schema.lift.carried(written(unclosed(at(bodies(title).head, "output_config", "format", "schema")).render))

  private val classification = closed(titles.head)
  private val probe = closed("anthropic: an answer that is not the schema's")
  private val ping = closed("anthropic: no tools, an answer schema with a description, cut at the token limit")
  private val findings = Answer.Schema.lift.carried(
    written(at(bodies("local with a key and strict tools").head, "response_format", "json_schema", "schema").render)
  )

  private def shape(of: Answer.Schema): Answer.Shape =
    Answer.Shape(of, Option.when(of == ping)(Answer.Description("one word back")))

  private val runner: ToolLoop.Runner = called =>
    val input = Json.parse(called.input.shown).toOption.flatMap(_.asObject)
    def field(name: String): Json = input.flatMap(_(name)).getOrElse(Json.string(""))
    if called.tool == ToolName("search") then
      Message.Text.lift.carried(
        written(s"""{"total":2,"query":${field("query").render},"hits":["zz2001_a","zz2002_b"]}""")
      )
    else
      Message.Text.lift.carried(written(s"""{"field":${field("field").render},"values":["Tin Trade","Bronze Age"]}"""))

  private val forcing: ToolLoop.Decider = spent =>
    if spent.completed == ToolLoop.Iteration(0) then ToolLoop.Decision.Continue
    else ToolLoop.Decision.FinishNow(ToolLoop.Reason("zz-stop"), Message.Text("Answer now with what you have."))

  private def step(scenario: Scenario): ToolLoop.Step[Document] =
    ToolLoop.Step(
      system = ToolLoop.System("You are a careful research assistant. Answer with JSON only."),
      prompt = Message.Text("Classify the source.\n<source>Tin was essential for bronze.</source>"),
      tools = if scenario.tools then offered else Vector.empty,
      answer = JsonAnswer.of[Document](shape(scenario.answer))(using JsonCodec.jsonValueCodec),
      maxIterations = ToolLoop.Iteration.lift.carried(AiTurn.Request.Iteration.of(scenario.iterations)),
      maxTokens = ToolLoop.MaxTokens.lift.carried(AiTurn.Request.MaxTokens.of(scenario.tokens))
    )

  private def run(up: Upstream, scenario: Scenario)(using Http^): Vector[String] =
    up.script(scenario.answers)
    val models = clients(providers(up.port, scenario))
    val ref = ModelRef(
      ModelRef.Provider.lift.carried(written(scenario.provider)),
      ModelRef.Model.lift.carried(written(scenario.model))
    )
    val head = Vector(s"## ${scenario.title}")
    models.client(ref) match
      case Left(problems) => head :+ s"client: refused: ${sentences(problems)}"
      case Right(client)  =>
        val decider = if scenario.forced then forcing else ToolLoop.Decider.never
        val engine = ToolLoop(step(scenario), runner, decider).run(client) match
          case Left(problems) => Vector(s"engine: provider error: ${sentences(problems)}")
          case Right(found)   => rendered(found)
        (head :+ s"client: ${ModelWording.named(ref).shown}") ++ up.requests ++ engine

  private def clients(settings: String)(using outbound: Http^): PluginModelClients^ =
    val layers = Layers
      .of(reference + "\n" + settings, Layers.UserFile.none, Map.empty)
      .fold(problem => fail(problem.toString), identity)
    val host = PluginHostConfig.settings(layers.resolved).fold(problems => fail(problems.toString), identity)
    val generation = PluginBoot(
      loader = getClass.getClassLoader,
      settings = host,
      environment = Map.empty,
      clock = TestComposition.clock,
      names = IdSource.counting(TestComposition.clock.instant())
    ).generation(layers.resolved, PluginSet.empty, PluginSet.Rebuild.Everything)
    PluginModelClients(
      Live.fixed(generation),
      Guarded(Duration.ofSeconds(30L), TestComposition.clock, ProviderCalled.Journal.none),
      outbound,
      PluginModelClients.Listening.Loopback,
      None
    )

  test("the providers are listed, a switched-off one among them, and doctor names why a model cannot run"):
    Http.open(client) {
      val models = clients(
        """histmersion.agents.providers.anthropic.api-key = "k-test"
          |histmersion.plugins.ai-openai.enabled = false""".stripMargin
      )
      val listed = models.providers.fold(problems => fail(problems.toString), identity)
      assertEquals(
        listed.map(found => (found.name, found.state)),
        Vector(
          ModelRef.Provider("anthropic") -> ModelClients.State.Registered,
          ModelRef.Provider("claude-code") -> ModelClients.State.Registered,
          ModelRef.Provider("codex") -> ModelClients.State.Registered,
          ModelRef.Provider("local") -> ModelClients.State.Registered,
          ModelRef.Provider("opencode") -> ModelClients.State.Registered,
          ModelRef.Provider("openai") -> ModelClients.State.SwitchedOff
        )
      )
      assertEquals(listed.head.features, Set(ModelClient.Feature.Tools, ModelClient.Feature.IterationMarkers))
      assertEquals(models.models(ModelRef.Provider("anthropic")), Right(Vector.empty))
      val sonnet = ModelRef(ModelRef.Provider("anthropic"), ModelRef.Model("claude-sonnet-4-5"))
      assertEquals(
        models.doctor(sonnet, ModelClients.Reach.Offline),
        Right(ModelClients.Doctor(sonnet, Vector.empty, Vector.empty))
      )
      val gpt = ModelRef(ModelRef.Provider("openai"), ModelRef.Model("gpt-5"))
      assertEquals(
        models.doctor(gpt, ModelClients.Reach.Offline).map(_.refused),
        Right(Vector(ModelClients.Problem.SwitchedOff(gpt, ModelClients.PluginName("ai-openai"))))
      )
      assertEquals(
        models.client(ModelRef(ModelRef.Provider("nowhere"), ModelRef.Model("m"))).left.map(_.toVector.map(sentence)),
        Left(Vector("nowhere:m: no AI provider 'nowhere' (one of: anthropic, claude-code, codex, local, opencode)"))
      )
    }

  private def sentences(problems: Problems): String = problems.toVector.map(sentence).mkString("; ")

  private def sentence(problem: Problem): String = ServerAnswers().wire(problem).text.shown

  private def rendered(result: ToolLoop.Result[Document]): Vector[String] =
    val usage = result.usage
    val answered = result.answer.fold(
      problem => s"failed: ${sentence(problem)}",
      document => writeToString(document)(using JsonCodec.jsonValueCodec)
    )
    Vector(
      s"answer: $answered",
      s"raw answer: ${result.raw.shown}",
      s"finish: ${ModelWording.finished(result.finish).shown}; iterations: ${result.iterations.shown}"
    ) ++ result.ran.map(ran =>
      s"tool call ${ran.call.id.shown} (iteration ${ran.iteration.shown}): ${ran.call.tool.shown} ${ran.call.input.shown} -> ${ran.output.shown}"
    ) ++ Vector(
      s"usage: input ${usage.input.shown}, output ${usage.output.shown}, cached ${usage.cacheRead.shown}, " +
        s"reasoning ${usage.reasoning.shown}, cache write ${usage.cacheWrite.shown}",
      s"engine usage: Usage(${usage.input.shown},${usage.output.shown},${usage.cacheRead.shown},${usage.cacheWrite.shown})"
    ) ++ result.calls.map(call =>
      s"call: ${call.servedBy.shown} input ${call.usage.input.shown} output ${call.usage.output.shown}"
    ) ++ Vector(
      s"served by: ${if result.servedBy.isEmpty then "-" else result.servedBy.map(_.shown).mkString(" + ")}",
      s"trace: ${result.history.flatMap(traced).mkString(" ")}"
    )

  private def traced(message: Message): Vector[String] = message match
    case Message.User(_)                => Vector("user")
    case Message.Assistant(_, calls)    => "assistant" +: calls.map(call => s"tool-call(${call.tool.shown})")
    case Message.ToolResult(_, tool, _) => Vector(s"tool(${tool.shown})")

  private def withoutAgent(block: Vector[String]): Vector[String] =
    block.filterNot(line => line.startsWith("  User-agent: ") || line.startsWith("  Accept-encoding: "))

  private lazy val compared: Vector[(String, Vector[String], Vector[String])] =
    val up = Upstream.start()
    val closed = Upstream.closed()
    try
      Http.open(client) {
        scenarios(port = up.port, shut = closed).map { scenario =>
          val now = run(up, scenario).map(
            _.replace(s"127.0.0.1:${up.port}", "127.0.0.1:<port>").replace(s"127.0.0.1:$closed", "127.0.0.1:<closed>")
          )
          (scenario.title, withoutAgent(s"## ${scenario.title}" +: section(scenario.title)), withoutAgent(now))
        }
      }
    finally up.stop()

  private def anthropic(title: String, answers: List[Reply]): Scenario =
    Scenario(
      title = s"anthropic: $title",
      provider = "anthropic",
      model = "claude-sonnet-4-5",
      answer = probe,
      iterations = 2,
      tokens = 16000,
      tools = true,
      forced = false,
      answers = answers,
      settings = ""
    )

  private def openai(title: String, answers: List[Reply]): Scenario =
    Scenario(
      title = title,
      provider = "openai",
      model = "gpt-5",
      answer = probe,
      iterations = 2,
      tokens = 16000,
      tools = true,
      forced = false,
      answers = answers,
      settings = ""
    )

  private def local(title: String, answers: List[Reply]): Scenario =
    Scenario(
      title = title,
      provider = "local",
      model = "qwen3-coder",
      answer = probe,
      iterations = 2,
      tokens = 16000,
      tools = true,
      forced = false,
      answers = answers,
      settings = ""
    )

  private def url(setting: String, value: String): String = s"""histmersion.agents.providers.$setting = "$value""""

  private def scenarios(port: Int, shut: Int): Vector[Scenario] =
    val search = Tool.Search
    val facets = Tool.Facets
    Vector(
      anthropic(
        "two tools, three iterations (the last without tools), a typed answer",
        List(
          claude(
            Vector(
              claudeText("Let me look."),
              claudeTool(
                search,
                id = "toolu_01",
                input = Input(
                  """{"query":"tin","topics":["trade"],"tags":["Tin Trade"],"authors":[],"status":["current"],"from":-3000,"to":-1000,"limit":5}"""
                )
              ),
              claudeTool(facets, id = "toolu_02", input = Input("""{"field":"tags","prefix":"Tin"}"""))
            ).mkString(","),
            Stop.ToolUse,
            Spent.ClaudeCached
          ),
          claude(
            claudeTool(facets, id = "toolu_03", input = Input("""{"field":"topics"}""")),
            Stop.ToolUse,
            Spent.Claude
          ),
          claude(
            claudeText(Answers.classification) + "," + claudeText("ignored second block"),
            Stop.EndTurn,
            Spent.ClaudeCached,
            Served("claude-sonnet-4-5-20250929-b")
          )
        )
      ).adjusted(answer = classification, iterations = 3),
      anthropic(
        "a natural stop on the second iteration, a tool the step does not allow",
        List(
          claude(
            claudeTool(Tool.Query, id = "toolu_09", input = Input("""{"sql":"DELETE FROM sources"}""")),
            Stop.ToolUse,
            Spent.ClaudeCached
          ),
          claude(claudeText(Answers.probe), Stop.EndTurn, Spent.Claude)
        )
      ).adjusted(iterations = 6, tokens = 2000),
      anthropic(
        "no tools, an answer schema with a description, cut at the token limit",
        List(claude(claudeText("""{"word":"po"""), Stop.MaxTokens, Spent.Claude))
      ).adjusted(answer = ping, tokens = 64, tools = false),
      anthropic(
        "an answer that is not the schema's",
        List(claude(claudeText("""{"title":"no citekey"}"""), Stop.EndTurn, Spent.Claude))
      ).adjusted(iterations = 1),
      anthropic("a model without structured output", Nil).adjusted(model = "claude-3-haiku-20240307"),
      anthropic("HTTP 500", List(failed(500, claudeError(Kind("api_error"), "Internal server error")))),
      anthropic("HTTP 529 overloaded", List(failed(529, claudeError(Kind("overloaded_error"), "Overloaded")))),
      anthropic(
        "HTTP 429 with retry-after",
        List(
          failed(
            429,
            claudeError(Kind("rate_limit_error"), "Number of request tokens has exceeded your per-minute rate limit")
          )
        )
      ),
      anthropic("HTTP 401", List(failed(401, claudeError(Kind("authentication_error"), "invalid x-api-key")))),
      anthropic("an error answer that is not JSON", List(failed(502, "<html>Bad Gateway</html>"))),
      anthropic("a malformed body", List(failed(200, """{"id":"msg_01zz","type":"message","content":"oops"""))),
      anthropic(
        "a body missing its usage",
        List(
          failed(
            200,
            s"""{"id":"msg_01zz","type":"message","role":"assistant","model":"claude-sonnet-4-5","content":[${claudeText(
                Answers.probe
              )}],"stop_reason":"end_turn"}"""
          )
        )
      ),
      anthropic("nothing listens", Nil).adjusted(settings = url("anthropic.base-url", s"http://127.0.0.1:$shut")),
      anthropic("no key", Nil).adjusted(settings = url("anthropic.api-key", "")),
      anthropic("a base URL that is not one", Nil)
        .adjusted(settings = url("anthropic.base-url", "http://127.0.0.1:port/x")),
      anthropic("a relative base URL", Nil).adjusted(settings = url("anthropic.base-url", "not a url")),
      anthropic(
        "the final answer forced on the second iteration",
        List(
          claude(
            claudeTool(facets, id = "toolu_05", input = Input("""{"field":"tags"}""")),
            Stop.ToolUse,
            Spent.Claude
          ),
          claude(claudeText(Answers.probe), Stop.EndTurn, Spent.Claude)
        )
      ).adjusted(iterations = 5, forced = true),
      anthropic("an error in a 200 answer", List(failed(200, claudeError(Kind("overloaded_error"), "Overloaded")))),
      anthropic("a 200 answer that is a JSON array", List(failed(200, "[]"))),
      anthropic("an error answer with an empty body", List(failed(500, ""))),
      anthropic("no answer within timeout-seconds", List(Reply(200, "{}", Delay.Late)))
        .adjusted(settings = "histmersion.agents.providers.anthropic.timeout-seconds = 1"),
      anthropic(
        "a base URL with a trailing slash",
        List(claude(claudeText(Answers.probe), Stop.EndTurn, Spent.Claude))
      ).adjusted(iterations = 1, settings = url("anthropic.base-url", s"http://127.0.0.1:$port/anthropic/")),
      anthropic("an ftp base URL", Nil).adjusted(settings = url("anthropic.base-url", "ftp://127.0.0.1/x")),
      anthropic("switched off", Nil).adjusted(settings = "histmersion.plugins.ai-anthropic.enabled = false"),
      openai(
        "openai (strict tools): two tools, three iterations, a call without an id, a typed answer",
        List(
          chat(
            openaiTools(
              openaiCall(
                Some("call_zzA"),
                search,
                Input(
                  """{"query":"tin","topics":["trade"],"tags":[],"authors":[],"status":[],"from":null,"to":null,"sort":null,"limit":5,"offset":null}"""
                )
              ),
              openaiCall(None, facets, Input("""{"field":"tags","prefix":null}"""))
            ),
            Stop.ToolCalls,
            Spent.OpenAiDetailed
          ),
          chat(
            openaiTools(openaiCall(Some("call_zzB"), facets, Input("""{"field":"topics"}"""))),
            Stop.ToolCalls,
            Spent.OpenAi
          ),
          chat(openaiText(Answers.classification), Stop.Done, Spent.OpenAiDetailed, Served("gpt-5-2025-08-07-b"))
        )
      ).adjusted(answer = classification, iterations = 3),
      openai(
        "openai (strict tools off): a natural stop, an answer schema with a description",
        List(
          chat(
            openaiTools(openaiCall(Some("call_zzC"), facets, Input("""{"field":"tags"}"""))),
            Stop.ToolCalls,
            Spent.OpenAi
          ),
          chat(openaiText("""{"word":"pong"}"""), Stop.Done, Spent.OpenAi)
        )
      ).adjusted(
        answer = ping,
        iterations = 4,
        tokens = 500,
        settings = "histmersion.agents.providers.openai.strict-tools = false"
      ),
      openai(
        "openai: cut at the token limit",
        List(chat(openaiText("""{"citekey":"zz"""), Stop.Length, Spent.OpenAi))
      ).adjusted(tokens = 32),
      openai(
        "openai: a content filter stop",
        List(chat("""{"role":"assistant","content":null}""", Stop.ContentFilter, Spent.OpenAi))
      ),
      openai(
        "openai: HTTP 500",
        List(
          failed(
            500,
            openaiError(
              "The server had an error while processing your request.",
              Kind("server_error"),
              Code("server_error")
            )
          )
        )
      ),
      openai(
        "openai: HTTP 429 with retry-after",
        List(
          failed(
            429,
            openaiError("Rate limit reached for gpt-5 on tokens per min.", Kind("tokens"), Code("rate_limit_exceeded"))
          )
        )
      ),
      openai(
        "openai: HTTP 401",
        List(
          failed(
            401,
            openaiError("Incorrect API key provided.", Kind("invalid_request_error"), Code("invalid_api_key"))
          )
        )
      ),
      openai("openai: a malformed body", List(failed(200, """{"id":"chatcmpl-zz1","choices":"oops"}"""))),
      openai("openai: an error answer that is not JSON", List(failed(503, "upstream unavailable"))),
      openai(
        "openai: text beside a tool call, a call without a function name",
        List(
          chat(
            s"""{"role":"assistant","content":"Checking the tags.","tool_calls":[${openaiCall(
                Some("call_zzD"),
                facets,
                Input("""{"field":"tags"}""")
              )},{"id":"call_zzE","type":"function","function":{"arguments":"{}"}}]}""",
            Stop.ToolCalls,
            Spent.OpenAi
          ),
          chat(openaiText(Answers.probe), Stop.Done, Spent.OpenAi)
        )
      ).adjusted(iterations = 3),
      openai("openai: a 200 answer that is a JSON array", List(failed(200, "[]"))),
      openai("openai: a choice without its role", List(chat("""{"content":"x"}""", Stop.Done, Spent.OpenAi))),
      openai(
        "openai: an answer without its usage",
        List(
          failed(
            200,
            s"""{"id":"chatcmpl-zz1","object":"chat.completion","created":1761900000,"model":"gpt-5","choices":[{"index":0,"message":${openaiText(
                Answers.probe
              )},"finish_reason":"stop"}]}"""
          )
        )
      ),
      openai(
        "openai: an error object without a message",
        List(failed(500, """{"error":{"type":"server_error","code":null}}"""))
      ),
      openai("openai: an error that is null", List(failed(500, """{"error":null}"""))),
      openai(
        "openai: HTTP 404 in another shape",
        List(failed(404, """{"statusCode":404,"message":"Resource not found"}"""))
      ),
      openai("openai: HTTP 400 with a long body", List(failed(400, "x" * 700))),
      openai("openai: no key", Nil).adjusted(settings = url("openai.api-key", "")),
      local(
        "local (no key): two tools, two iterations",
        List(
          chat(
            openaiTools(openaiCall(Some("call_1"), search, Input("""{"query":"tin"}"""))),
            Stop.ToolCalls,
            Spent.OpenAi,
            Served("qwen3-coder")
          ),
          chat(openaiText(Answers.probe), Stop.Done, Spent.OpenAi, Served("qwen3-coder"))
        )
      ),
      local(
        "local with a key and strict tools",
        List(chat(openaiText("""{"findings":[]}"""), Stop.Done, Spent.OpenAi, Served("qwen3-coder")))
      ).adjusted(
        answer = findings,
        iterations = 1,
        settings = """histmersion.agents.providers.local { api-key = "k-local", strict-tools = true }"""
      ),
      local(
        "local: a base URL with a trailing slash",
        List(chat(openaiText(Answers.probe), Stop.Done, Spent.OpenAi, Served("qwen3-coder")))
      ).adjusted(iterations = 1, settings = url("local.base-url", s"http://127.0.0.1:$port/local/v1/")),
      local("local: nothing listens", Nil).adjusted(settings = url("local.base-url", s"http://127.0.0.1:$shut/v1"))
    )

  test("the transcript is master's, whole"):
    assertEquals(
      HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(recorded.getBytes("UTF-8"))),
      "0254a082dbbe542d5af659a3b7af78af3c5ee8cb7c7da61e48cce872496584c6"
    )
    assertEquals(titles.size, 46)
    assertEquals(compared.map(_._1), titles)

  test("every request, every outcome line: master's, or the intended difference"):
    val differing = compared.flatMap { (title, was, now) =>
      was.zipAll(now, "<none>", "<none>").collect {
        case (before, after) if before != after => (title, before, after)
      }
    }
    assertEquals(differing.map(_._1), intended.map(_._1))
    assertEquals(differing.map(_._3), intended.map(_._3))
    assertEquals(
      differing.zip(intended).filterNot((found, expected) => found._2.startsWith(expected._2)),
      Vector.empty
    )

  test("the 46 requests are master's, byte for byte but the host client's own headers"):
    val requests = compared.flatMap((_, was, now) => was.filter(_.startsWith("  ")).zip(now.filter(_.startsWith("  "))))
    assertEquals(requests.filter((before, after) => before != after), Vector.empty)
    assertEquals(compared.map(_._2.count(_.startsWith("request "))).sum, 46)

  private def intended: Vector[(String, String, String)] =
    def failed(model: String): String = s"engine: provider error: the call to $model failed: "
    val sonnet = failed("anthropic:claude-sonnet-4-5")
    val messages = "http://127.0.0.1:<port>/anthropic/v1/messages"
    val unset = "client: refused: histmersion.agents.providers"
    val unusable =
      "client: refused: histmersion.agents.providers.anthropic.base-url is not an http or https URL with a host"
    Vector(
      (
        "anthropic: a model without structured output",
        failed("anthropic:claude-3-haiku-20240307").take(60),
        failed("anthropic:claude-3-haiku-20240307") + "Model 'claude-3-haiku-20240307' does not support structured " +
          "output. Structured output is only supported by Claude 4.1+ models (e.g., claude-sonnet-4-5, " +
          "claude-opus-4-1-20250805)."
      ),
      (
        "anthropic: a malformed body",
        sonnet.take(60),
        s"${sonnet}anthropic's answer at $messages is not JSON — the answer is not JSON"
      ),
      (
        "anthropic: nothing listens",
        sonnet.take(60),
        s"${sonnet}cannot reach http://127.0.0.1:<closed>/v1/messages — no connection"
      ),
      ("anthropic: no key", unset.take(60), s"$unset.anthropic.api-key is not set"),
      ("anthropic: a base URL that is not one", unset.take(60), unusable),
      ("anthropic: a relative base URL", "client: anthropic:claude-sonnet-4-5", unusable),
      ("anthropic: a relative base URL", sonnet.take(60), "<none>"),
      (
        "anthropic: no answer within timeout-seconds",
        sonnet.take(60),
        s"${sonnet}cannot reach $messages — no answer within 1 s"
      ),
      ("anthropic: an ftp base URL", "client: anthropic:claude-sonnet-4-5", unusable),
      ("anthropic: an ftp base URL", sonnet.take(60), "<none>"),
      ("openai: no key", unset.take(60), s"$unset.openai.api-key is not set"),
      (
        "local: nothing listens",
        failed("local:qwen3-coder").take(60),
        failed("local:qwen3-coder") + "cannot reach http://127.0.0.1:<closed>/v1/chat/completions — no connection"
      )
    )

object AiTrafficSuite:

  enum Delay derives CanEqual:
    case Prompt, Late

  final case class Reply(status: Int, body: String, delay: Delay)

  final case class Input(json: String)
  final case class Kind(name: String)
  final case class Code(name: String)
  final case class Served(model: String)

  enum Tool(val wire: String):
    case Search extends Tool("search")
    case Facets extends Tool("facets")
    case Query extends Tool("query")

  enum Stop(val wire: String):
    case EndTurn extends Stop("end_turn")
    case ToolUse extends Stop("tool_use")
    case MaxTokens extends Stop("max_tokens")
    case Done extends Stop("stop")
    case ToolCalls extends Stop("tool_calls")
    case Length extends Stop("length")
    case ContentFilter extends Stop("content_filter")

  enum Spent(val json: String):
    case ClaudeCached
        extends Spent(
          """{"input_tokens":1200,"output_tokens":80,"cache_creation_input_tokens":300,"cache_read_input_tokens":500}"""
        )
    case Claude extends Spent("""{"input_tokens":900,"output_tokens":40}""")
    case OpenAiDetailed
        extends Spent(
          """{"prompt_tokens":900,"completion_tokens":40,"total_tokens":940,"prompt_tokens_details":{"cached_tokens":256,"audio_tokens":0},"completion_tokens_details":{"reasoning_tokens":12,"audio_tokens":0,"accepted_prediction_tokens":0,"rejected_prediction_tokens":0}}"""
        )
    case OpenAi extends Spent("""{"prompt_tokens":700,"completion_tokens":30,"total_tokens":730}""")

  final case class Scenario(
      title: String,
      provider: String,
      model: String,
      answer: Answer.Schema,
      iterations: Int,
      tokens: Int,
      tools: Boolean,
      forced: Boolean,
      answers: List[Reply],
      settings: String
  ):
    def adjusted(
        answer: Answer.Schema = answer,
        iterations: Int = iterations,
        tokens: Int = tokens,
        tools: Boolean = tools,
        forced: Boolean = forced,
        settings: String = settings,
        model: String = model
    ): Scenario =
      Scenario(
        title = title,
        provider = provider,
        model = model,
        answer = answer,
        iterations = iterations,
        tokens = tokens,
        tools = tools,
        forced = forced,
        answers = answers,
        settings = settings
      )

  object Answers:
    def classification: String =
      """{"summary":"Tin reached the Aegean by sea.","topics":["trade"],"regions":["Anatolia"],"tags":["Tin Trade"],"period":null,"status":"current","statusEvidence":"widely cited"}"""
    def probe: String = """{"citekey":"zz2001_a","title":"Tin","year":2001}"""

  private def quoted(text: String): String = Json.string(text).render

  def failed(status: Int, body: String): Reply = Reply(status, body, Delay.Prompt)

  def claude(content: String, stop: Stop, usage: Spent, served: Served = Served("claude-sonnet-4-5-20250929")): Reply =
    Reply(
      200,
      s"""{"id":"msg_01zz","type":"message","role":"assistant","model":"${served.model}","content":[$content],"stop_reason":"${stop.wire}","stop_sequence":null,"usage":${usage.json}}""",
      Delay.Prompt
    )

  def claudeText(text: String): String = s"""{"type":"text","text":${quoted(text)}}"""

  def claudeTool(tool: Tool, id: String, input: Input): String =
    s"""{"type":"tool_use","id":"$id","name":"${tool.wire}","input":${input.json}}"""

  def claudeError(kind: Kind, message: String): String =
    s"""{"type":"error","error":{"type":"${kind.name}","message":"$message"}}"""

  def chat(message: String, stop: Stop, usage: Spent, served: Served = Served("gpt-5-2025-08-07")): Reply =
    Reply(
      200,
      s"""{"id":"chatcmpl-zz1","object":"chat.completion","created":1761900000,"model":"${served.model}","choices":[{"index":0,"message":$message,"logprobs":null,"finish_reason":"${stop.wire}"}],"usage":${usage.json},"system_fingerprint":"fp_zz"}""",
      Delay.Prompt
    )

  def openaiText(text: String): String = s"""{"role":"assistant","content":${quoted(text)},"refusal":null}"""

  def openaiTools(calls: String*): String =
    s"""{"role":"assistant","content":null,"tool_calls":[${calls.mkString(",")}]}"""

  def openaiCall(id: Option[String], tool: Tool, arguments: Input): String =
    s"""{${id.fold("")(found =>
        s""""id":"$found","""
      )}"type":"function","function":{"name":"${tool.wire}","arguments":${quoted(arguments.json)}}}"""

  def openaiError(message: String, kind: Kind, code: Code): String =
    s"""{"error":{"message":"$message","type":"${kind.name}","param":null,"code":"${code.name}"}}"""

  def reference: String =
    val source = Source.fromResource("reference.conf")
    try source.mkString
    finally source.close()

  def client: Client = Client(
    Client.Agent("histmersion-test"),
    Client.Seconds(5L),
    Client.Seconds(5L),
    Client.Streaming(Client.ChunkBytes(65536), Client.HeadBytes(65536L))
  )

  def providers(port: Int, scenario: Scenario): String =
    s"""histmersion.agents.providers {
       |  anthropic { base-url = "http://127.0.0.1:$port/anthropic", api-key = "k-test" }
       |  openai { base-url = "http://127.0.0.1:$port/openai/v1", api-key = "k-test" }
       |  local { base-url = "http://127.0.0.1:$port/local/v1" }
       |}
       |${scenario.settings}""".stripMargin

  final class Upstream private (server: HttpServer, state: AtomicReference[Upstream.State]):
    def port: Int = server.getAddress.getPort
    def script(replies: List[Reply]): Unit = state.set(Upstream.State(replies, Vector.empty, 0))
    def requests: Vector[String] = state.get().logged
    def stop(): Unit = server.stop(0)

  object Upstream:
    final case class State(left: List[Reply], logged: Vector[String], count: Int)

    def closed(): Int =
      val server = HttpServer.create(InetSocketAddress(InetAddress.getLoopbackAddress, 0), 0)
      val port = server.getAddress.getPort
      server.start()
      server.stop(0)
      port

    def start(): Upstream =
      val state = AtomicReference(State(List.empty, Vector.empty, 0))
      val server = HttpServer.create(InetSocketAddress(InetAddress.getLoopbackAddress, 0), 0)
      server.createContext(
        "/",
        exchange =>
          val headers = exchange.getRequestHeaders.asScala.toVector
            .flatMap((name, values) => values.asScala.map(name -> _))
            .sortBy((name, value) => (name.toLowerCase(Locale.ROOT), value))
          val body = String(exchange.getRequestBody.readAllBytes(), "UTF-8")
          val reply = state.get().left.headOption.getOrElse(Reply(599, "no scripted answer", Delay.Prompt))
          val _ = state.updateAndGet { before =>
            val count = before.count + 1
            val block =
              Vector(s"request $count", s"  ${exchange.getRequestMethod} ${exchange.getRequestURI.getRawPath}") ++
                headers.map((name, value) => s"  $name: $value") ++
                Vector(s"  body: $body", s"  -> ${reply.status.toString}")
            State(before.left.drop(1), before.logged ++ block, count)
          }
          if reply.delay == Delay.Late then
            val _ = CountDownLatch(1).await(2500L, TimeUnit.MILLISECONDS)
          val bytes = reply.body.getBytes("UTF-8")
          exchange.getResponseHeaders.add("Content-Type", "application/json")
          exchange.sendResponseHeaders(reply.status, if bytes.isEmpty then -1L else bytes.length.toLong)
          if bytes.nonEmpty then exchange.getResponseBody.write(bytes)
          exchange.close()
      )
      server.start()
      Upstream(server, state)
