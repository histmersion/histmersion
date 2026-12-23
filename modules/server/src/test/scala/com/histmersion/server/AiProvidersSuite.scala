package com.histmersion
package server

import config.plugins.{PluginHostConfig, PluginsConfig}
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
  PluginModelClients,
  ToolLoop
}
import domain.kernel.entity.IdSource
import domain.kernel.problem.{Problem, Problems}
import kernel.boundary.text.Show.shown
import plugin.api.{Plugin, Registry}
import util.http.{Client, Http}
import util.plugins.{PluginHost, PluginSet, ProviderCalled}
import util.plugins.guard.{Guarded, PluginLog}
import util.process.Processes
import util.runtime.{Live, Plan}

import hearth.kindlings.jsoniterjson.Json as Document
import hearth.kindlings.jsoniterjson.codec.JsonCodec
import munit.FunSuite

import java.time.Duration
import java.util.concurrent.atomic.AtomicReference

import scala.io.Source

final class AiProvidersSuite extends FunSuite:
  import AiProvidersSuite.*

  private val logged: AtomicReference[Vector[String]] = AtomicReference(Vector.empty)

  private object Captured extends PluginLog.Sink:
    def written(level: PluginLog.Level, text: PluginLog.Text): Unit =
      val _ = logged.updateAndGet(_ :+ text.shown)

  private val guarded = Guarded(Duration.ofSeconds(30L), TestComposition.clock, ProviderCalled.Journal.none)

  private def generation(
      settings: String,
      environment: Map[String, String] = Map.empty,
      previous: PluginSet = PluginSet.empty,
      rebuild: PluginSet.Rebuild = PluginSet.Rebuild.Everything
  )(using outbound: Http^): PluginSet =
    val layers = Layers
      .of(reference + "\n" + settings, Layers.UserFile.none, environment)
      .fold(problem => fail(problem.toString), identity)
    val host = PluginHostConfig.settings(layers.resolved).fold(problems => fail(problems.toString), identity)
    PluginHost(
      guarded,
      PluginLog(_, Captured),
      outbound,
      Processes.launching(host.bounds),
      IdSource.counting(TestComposition.clock.instant())
    ).generation(
      guarded.discover(getClass.getClassLoader),
      PluginsConfig.of(layers.resolved, environment),
      previous,
      rebuild
    )

  private def clients(set: PluginSet, listening: PluginModelClients.Listening = PluginModelClients.Listening.Loopback)(
      using outbound: Http^
  ): PluginModelClients^ = PluginModelClients(Live.fixed(set), guarded, outbound, listening, None)

  private def sentences(problems: Problems): Vector[String] = problems.toVector.map(sentence)

  private def sentence(problem: Problem): String = ServerAnswers().wire(problem).text.shown

  private val echo = ModelRef(ModelRef.Provider("hello-ai"), ModelRef.Model("echo"))

  private val scripted =
    """histmersion.plugins.hello-ai {
      |  enabled = true
      |  answer = "{\"citekey\":\"zz2001_a\",\"title\":\"Tin\"}"
      |  tool = "search"
      |  input = "{\"query\":\"tin\"}"
      |}""".stripMargin

  private val search = ModelTurn.Offered(
    ToolName("search"),
    AgentTool.Contribution.Description("Search the corpus"),
    AgentTool.Contribution.Schema("""{"type":"object"}""")
  )

  private def step(iterations: ToolLoop.Iteration): ToolLoop.Step[Document] =
    ToolLoop.Step(
      system = ToolLoop.System("Answer with JSON only."),
      prompt = Message.Text("Classify the source."),
      tools = Vector(search),
      answer = JsonAnswer.of[Document](
        Answer.Shape(Answer.Schema("""{"type":"object","required":["citekey","title"]}"""), None)
      )(using JsonCodec.jsonValueCodec),
      maxIterations = iterations,
      maxTokens = ToolLoop.MaxTokens(1000)
    )

  private val runner: ToolLoop.Runner = _ => Message.Text("""{"hits":["zz2001_a"]}""")

  test("a third-party provider registers beside the first-party ones; a reserved or malformed name is refused"):
    Http.open(client) {
      val set = generation(scripted)
      assertEquals(set.status(Plugin.Info.Id("hello-ai")), Some(PluginSet.Status.Registered))
      assertEquals(
        set.ai.map(entry => (entry.id, entry.plugin)).toSet,
        Set(
          Registry.Id("anthropic") -> Plugin.Info.Id("ai-anthropic"),
          Registry.Id("openai") -> Plugin.Info.Id("ai-openai"),
          Registry.Id("local") -> Plugin.Info.Id("ai-local"),
          Registry.Id("claude-code") -> Plugin.Info.Id("ai-claude-code"),
          Registry.Id("codex") -> Plugin.Info.Id("ai-codex"),
          Registry.Id("opencode") -> Plugin.Info.Id("ai-opencode"),
          Registry.Id("hello-ai") -> Plugin.Info.Id("hello-ai")
        )
      )
      val taken = generation(scripted + "\nhistmersion.plugins.hello-ai.name = \"local\"")
      assert(taken.status(Plugin.Info.Id("hello-ai")).exists(_ != PluginSet.Status.Registered))
      assertEquals(taken.ai.filter(_.id == Registry.Id("local")).map(_.plugin), Vector(Plugin.Info.Id("ai-local")))
      val free = generation(
        scripted + "\nhistmersion.plugins.hello-ai.name = \"local\"\nhistmersion.plugins.ai-local.enabled = false"
      )
      assert(free.status(Plugin.Info.Id("hello-ai")).exists(_ != PluginSet.Status.Registered))
      assertEquals(free.ai.filter(_.id == Registry.Id("local")), Vector.empty)
      val malformed = generation(scripted + "\nhistmersion.plugins.hello-ai.name = \"Not_Kebab\"")
      assert(malformed.status(Plugin.Info.Id("hello-ai")).exists(_ != PluginSet.Status.Registered))
      assertEquals(malformed.ai.map(_.plugin).toSet.contains(Plugin.Info.Id("hello-ai")), false)
    }

  test("a provider switched off by its settings or the environment is refused by name; an unknown one is named"):
    Http.open(client) {
      val set = generation("", Map("HISTMERSION_PLUGIN_AI_LOCAL_ENABLED" -> "false"))
      assertEquals(set.status(Plugin.Info.Id("ai-local")), Some(PluginSet.Status.Disabled))
      val models = clients(set)
      assertEquals(
        models.client(ModelRef(ModelRef.Provider("local"), ModelRef.Model("qwen"))).left.map(sentences),
        Left(Vector("local:qwen: the local provider is switched off (histmersion.plugins.ai-local.enabled = false)"))
      )
      assertEquals(
        models.client(echo).left.map(sentences),
        Left(
          Vector("hello-ai:echo: the hello-ai provider is switched off (histmersion.plugins.hello-ai.enabled = false)")
        )
      )
      assertEquals(
        models.client(ModelRef(ModelRef.Provider("gemini"), ModelRef.Model("pro"))).left.map(sentences),
        Left(Vector("gemini:pro: no AI provider 'gemini' (one of: anthropic, claude-code, codex, openai, opencode)"))
      )
    }

  test("the factory: a plugin provider becomes its client; its own check and the loopback rule apply"):
    Http.open(client) {
      val set = generation(scripted)
      assert(clients(set).client(echo).isRight)
      assertEquals(
        clients(set).client(ModelRef(ModelRef.Provider("hello-ai"), ModelRef.Model("broken"))).left.map(sentences),
        Left(Vector("the model 'broken' cannot be built (a test of the check)"))
      )
      val personal = generation(scripted + "\nhistmersion.plugins.hello-ai.personal = true")
      assertEquals(
        clients(personal, PluginModelClients.Listening.Remote).client(echo).left.map(sentences),
        Left(
          Vector(
            "hello-ai:echo: a provider that spends the person's own plan runs only while the server listens on loopback"
          )
        )
      )
      assert(clients(personal).client(echo).isRight)
    }

  test("a plugin's turns run in the host's loop: its tool call runs, the answer is decoded, each turn counted"):
    Http.open(client) {
      val model = clients(generation(scripted)).client(echo).fold(problems => fail(problems.toString), identity)
      assertEquals(model.features, Set(ModelClient.Feature.Tools))
      val result = ToolLoop(step(ToolLoop.Iteration(3)), runner, ToolLoop.Decider.never)
        .run(model)
        .fold(problems => fail(problems.toString), identity)
      assertEquals(result.finish, ToolLoop.Finish.Answered)
      assertEquals(result.iterations, ToolLoop.Iteration(2))
      assertEquals(
        result.ran.map(ran => (ran.call.id, ran.call.tool, ran.call.input)),
        Vector((Message.Call.Id("hello-1"), ToolName("search"), Message.Call.Input("""{"query":"tin"}""")))
      )
      assertEquals(result.raw, Message.Text("""{"citekey":"zz2001_a","title":"Tin"}"""))
      assert(result.answer.isRight, result.answer.toString)
      assertEquals(result.servedBy, Vector(ModelTurn.ServedBy("echo-scripted")))
      assertEquals(result.calls.size, 2)
      val last = ToolLoop(step(ToolLoop.Iteration(1)), runner, ToolLoop.Decider.never)
        .run(model)
        .fold(problems => fail(problems.toString), identity)
      assertEquals(last.ran, Vector.empty)
      assertEquals(last.finish, ToolLoop.Finish.IterationLimit)
    }

  test("a plugin's plan limit, its models and its doctor"):
    Http.open(client) {
      val models = clients(generation(scripted))
      val limited = ModelRef(ModelRef.Provider("hello-ai"), ModelRef.Model("limited"))
      val model = models.client(limited).fold(problems => fail(problems.toString), identity)
      assertEquals(
        ToolLoop(step(ToolLoop.Iteration(2)), runner, ToolLoop.Decider.never).run(model).left.map(_.toVector),
        Left(Vector(ModelClients.Problem.Limited(limited, None)))
      )
      assertEquals(models.models(ModelRef.Provider("hello-ai")), Right(Vector(echo, limited)))
      assertEquals(
        models.doctor(echo, ModelClients.Reach.Offline).map(_.checks),
        Right(
          Vector(
            ModelClients.Check(
              ModelClients.Title("script"),
              ModelClients.Check.Level.Ok,
              ModelClients.Title("a scripted reply")
            ),
            ModelClients.Check(
              ModelClients.Title("token"),
              ModelClients.Check.Level.Ok,
              ModelClients.Title("none asked")
            )
          )
        )
      )
    }

  test("a targeted reload rebuilds only the plugin whose settings changed; a client in flight keeps its generation"):
    Http.open(client) {
      logged.set(Vector.empty)
      val first = generation(scripted)
      val inFlight = clients(first).client(echo).fold(problems => fail(problems.toString), identity)
      val keyedRebuild = PluginsConfig.rebuild(Set(Plan.Key("histmersion.agents.providers.openai.api-key")))
      assertEquals(keyedRebuild, PluginSet.Rebuild.Only(Set(Plugin.Info.Id("ai-openai"))))
      val keyed = generation(scripted, previous = first, rebuild = keyedRebuild)
      assertEquals(keyed.status(Plugin.Info.Id("hello-ai")), Some(PluginSet.Status.Registered))
      assertEquals(logged.get().count(_.startsWith("hello-ai:")), 1)
      val changed =
        scripted + "\nhistmersion.plugins.hello-ai.answer = \"{\\\"citekey\\\":\\\"zz2\\\",\\\"title\\\":\\\"Bronze\\\"}\""
      val ownRebuild = PluginsConfig.rebuild(Set(Plan.Key("histmersion.plugins.hello-ai.answer")))
      assertEquals(ownRebuild, PluginSet.Rebuild.Only(Set(Plugin.Info.Id("hello-ai"))))
      val second = generation(changed, previous = keyed, rebuild = ownRebuild)
      assertEquals(logged.get().count(_.startsWith("hello-ai:")), 2)
      assertEquals(second.ai.map(_.id).toSet, first.ai.map(_.id).toSet)
      val earlier = ToolLoop(step(ToolLoop.Iteration(1)), runner, ToolLoop.Decider.never)
        .run(inFlight)
        .fold(problems => fail(problems.toString), identity)
      assertEquals(earlier.raw, Message.Text("""{"citekey":"zz2001_a","title":"Tin"}"""))
      val now = clients(second).client(echo).fold(problems => fail(problems.toString), identity)
      val later = ToolLoop(step(ToolLoop.Iteration(1)), runner, ToolLoop.Decider.never)
        .run(now)
        .fold(problems => fail(problems.toString), identity)
      assertEquals(later.raw, Message.Text("""{"citekey":"zz2","title":"Bronze"}"""))
    }

  test("no key reaches a plugin's log line, a problem or the generation's record"):
    Http.open(client) {
      logged.set(Vector.empty)
      val sentinel = "k-sentinel-4711"
      val set = generation(
        s"""histmersion.agents.providers.anthropic { api-key = "$sentinel", base-url = "http://127.0.0.1:1/anthropic" }
           |$scripted""".stripMargin
      )
      val sonnet = ModelRef(ModelRef.Provider("anthropic"), ModelRef.Model("claude-sonnet-4-5"))
      val model = clients(set).client(sonnet).fold(problems => fail(problems.toString), identity)
      val outcome = ToolLoop(step(ToolLoop.Iteration(1)), runner, ToolLoop.Decider.never).run(model)
      val problems = outcome.left.toOption.fold(Vector.empty[Problem])(_.toVector)
      assert(problems.nonEmpty, outcome.toString)
      val seen = (problems.map(sentence) ++ problems.map(_.toString) ++ logged.get() :+ set.toString).mkString("\n")
      assert(logged.get().nonEmpty)
      assert(!seen.contains(sentinel), seen)
      assert(!seen.contains("Classify the source."), seen)
    }

  test("a credential the provider asks for must resolve; doctor says it was given, never what it is"):
    Http.open(client) {
      val tokened = scripted + "\nhistmersion.plugins.hello-ai.token = \"env:HISTMERSION_PLUGIN_SECRET_ZQ_HELLO_AI\""
      val missing = generation(tokened)
      assert(missing.status(Plugin.Info.Id("hello-ai")).exists(_ != PluginSet.Status.Registered))
      assertEquals(missing.ai.filter(_.id == Registry.Id("hello-ai")), Vector.empty)
      val given_ = generation(tokened, Map("HISTMERSION_PLUGIN_SECRET_ZQ_HELLO_AI" -> "t-sentinel-0815"))
      val checks = clients(given_).doctor(echo, ModelClients.Reach.Offline).map(_.checks.map(_.detail))
      assertEquals(
        checks,
        Right(Vector(ModelClients.Title("a scripted reply"), ModelClients.Title("given (never shown)")))
      )
      assert(!given_.toString.contains("t-sentinel-0815"))
    }

object AiProvidersSuite:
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
