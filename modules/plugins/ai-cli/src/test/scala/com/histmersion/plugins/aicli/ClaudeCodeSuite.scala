package com.histmersion
package plugins.aicli

import plugin.api.{AiFailure, AiMessage, AiRun, AiRuntime, AiTool, AiTurn, AiUsage, Http, Plugin, Settings}

import munit.FunSuite

final class ClaudeCodeSuite extends FunSuite:
  import ClaudeCodeSuite.*

  test("the plan probe: master's one turn on the probe model, no tools, no MCP, no session, no run token"):
    assertEquals(
      rendered(ClaudeCodeRuntime.probeArgv(settings, AiTurn.Request.Model("haiku"))),
      Vector(
        "-p",
        "--output-format",
        "stream-json",
        "--verbose",
        "--model",
        "haiku",
        "--max-turns",
        "1",
        "--no-session-persistence",
        "--setting-sources",
        "",
        "--system-prompt",
        "Reply with one word.",
        "--tools",
        "",
        "--strict-mcp-config",
        "--disable-slash-commands",
        "--permission-mode",
        "dontAsk"
      )
    )
    val env = applying(
      ClaudeCodeRuntime.probeEnvironment(settings, AiTurn.Request.MaxTokens(16)),
      Map("ANTHROPIC_API_KEY" -> "sk-x", "HISTMERSION_RUN_TOKEN" -> "t", "HISTMERSION_QUOTA_URL" -> "u")
    )
    assertEquals(env.get("CLAUDE_CODE_MAX_OUTPUT_TOKENS"), Some("16"))
    assertEquals(
      Vector("ANTHROPIC_API_KEY", "HISTMERSION_RUN_TOKEN", "HISTMERSION_QUOTA_URL").flatMap(env.get),
      Vector.empty
    )
    assertEquals(ClaudeCodeRuntime.probePrompt, AiRun.Launch.Input("quota"))

  test("argv: the generated plugin's agent and role settings; no hooks switch, no slash-command switch, our MCP only"):
    val shown = rendered(
      ClaudeCodeRuntime.argv(settings, step(offered, Some("article-skeptic")), agent, Some(ClaudeCodeRuntime.mcpPath))
    )
    def after(flag: String) = shown(shown.indexOf(flag) + 1)
    assertEquals(shown.take(1), Vector("-p"))
    assertEquals(after("--output-format"), "stream-json")
    assertEquals(after("--model"), "sonnet")
    assertEquals(after("--max-turns"), "5", "one turn more than the agent's, for the StructuredOutput call")
    assertEquals(after("--plugin-dir"), "/g/headless")
    assertEquals(after("--agent"), "histmersion-agents:article-skeptic")
    assertEquals(after("--settings"), "/g/roles/article-skeptic/settings.json")
    assertEquals(after("--setting-sources"), "", "the person's settings files and hooks stay out")
    assertEquals(after("--json-schema"), """{"type":"object"}""")
    assertEquals(after("--tools"), "", "built-in tools are off")
    assertEquals(after("--permission-mode"), "dontAsk")
    assertEquals(after("--mcp-config"), "/t/mcp.json")
    assertEquals(after("--allowedTools"), "mcp__histmersion__get_source,mcp__histmersion__search,StructuredOutput")
    assertEquals(
      after("--disallowedTools").split(',').toSet,
      known.filterNot(offered.contains).map(tool => s"mcp__histmersion__$tool").toSet
    )
    assert(shown.contains("--strict-mcp-config") && shown.contains("--no-session-persistence"))
    assert(!shown.contains("--disable-slash-commands"), "switched off in this configuration")
    assert(!shown.exists(_.contains("disableAllHooks")))
    assert(!shown.contains("--system-prompt-file") && !shown.contains("--bare"))

  test("argv: --disable-slash-commands by default, before the launch arguments, after the fixed ones"):
    val shown = rendered(
      ClaudeCodeRuntime.argv(
        disabled,
        step(Vector("get_source"), Some("article-skeptic")),
        agent,
        Some(ClaudeCodeRuntime.mcpPath)
      )
    )
    assertEquals(
      shown.slice(shown.indexOf("--setting-sources"), shown.indexOf("--setting-sources") + 3),
      Vector("--setting-sources", "", "--disable-slash-commands")
    )
    assert(!shown.contains("--bare") && !shown.contains("--exclude-dynamic-system-prompt-sections"), shown)

  test("argv: without a generated plugin the prompt goes as a file; a web role keeps the web tools"):
    val shown = rendered(
      ClaudeCodeRuntime.argv(
        settings,
        web(Vector.empty, None, Vector(AiRuntime.Step.Builtin("WebSearch"), AiRuntime.Step.Builtin("WebFetch"))),
        ClaudeCodeRuntime.Launch.SystemPrompt(AiRun.Path.Scratch(AiRun.File("s"))),
        None
      )
    )
    assertEquals(shown(shown.indexOf("--system-prompt-file") + 1), "/t/s")
    assertEquals(shown(shown.indexOf("--tools") + 1), "WebSearch,WebFetch")
    assertEquals(shown(shown.indexOf("--allowedTools") + 1), "WebSearch,WebFetch,StructuredOutput")
    assert(!shown.contains("--mcp-config") && !shown.contains("--disallowedTools") && !shown.contains("--plugin-dir"))

  test("argv: the extra arguments come last"):
    val extra = ClaudeCodeSettings(
      None,
      Vector("--debug", "x"),
      ClaudeCodeSettings.ApiKey.Removed,
      ClaudeCodeSettings.Loopback.Only,
      ClaudeCodeSettings.SlashCommands.Loaded,
      Plugin.Failure.Seconds(30L),
      Vector.empty
    )
    assertEquals(
      rendered(ClaudeCodeRuntime.argv(extra, step(Vector.empty, None), agent, None)).takeRight(2),
      Vector("--debug", "x")
    )

  test(
    "environment: the configured env applied first, then no Anthropic key, no claude.ai connectors, the run token and where to report"
  ):
    val env = ClaudeCodeSettings(
      Some(Settings.Text("~/c")),
      Vector.empty,
      ClaudeCodeSettings.ApiKey.Removed,
      ClaudeCodeSettings.Loopback.Only,
      ClaudeCodeSettings.SlashCommands.Disabled,
      Plugin.Failure.Seconds(30L),
      Vector(
        AiRun.Change.Put(AiRun.Change.Name("MY_FLAG"), text("x")),
        AiRun.Change.Remove(AiRun.Change.Name("PATH")),
        AiRun.Change.Put(AiRun.Change.Name("CLAUDE_CODE_MAX_OUTPUT_TOKENS"), text("99999")),
        AiRun.Change.Put(AiRun.Change.Name("HISTMERSION_RUN_TOKEN"), text("forged")),
        AiRun.Change.Put(AiRun.Change.Name("ANTHROPIC_API_KEY"), text("sk-y"))
      )
    )
    val applied = applying(
      ClaudeCodeRuntime.environment(env, step(offered, None)),
      Map("PATH" -> "/bin", "ANTHROPIC_AUTH_TOKEN" -> "t")
    )
    assertEquals(applied.get("MY_FLAG"), Some("x"))
    assert(
      !applied.contains("PATH") && !applied.contains("ANTHROPIC_API_KEY") && !applied.contains("ANTHROPIC_AUTH_TOKEN")
    )
    assertEquals(applied.get("CLAUDE_CODE_MAX_OUTPUT_TOKENS"), Some("2048"))
    assertEquals(applied.get("HISTMERSION_RUN_TOKEN"), Some("hmrt_1"))
    assertEquals(applied.get("HISTMERSION_QUOTA_URL"), Some("http://h/api/agents/quota/claude"))
    assertEquals(applied.get("ENABLE_CLAUDEAI_MCP_SERVERS"), Some("false"))
    assertEquals(applied.get("CLAUDE_CONFIG_DIR"), Some("<agents.providers.claude-code.config-dir>"))
    val kept = ClaudeCodeSettings(
      None,
      Vector.empty,
      ClaudeCodeSettings.ApiKey.Kept,
      ClaudeCodeSettings.Loopback.Only,
      ClaudeCodeSettings.SlashCommands.Disabled,
      Plugin.Failure.Seconds(30L),
      Vector.empty
    )
    assertEquals(
      applying(ClaudeCodeRuntime.environment(kept, step(offered, None)), Map("ANTHROPIC_API_KEY" -> "sk-x"))
        .get("ANTHROPIC_API_KEY"),
      Some("sk-x")
    )

  test("mcp config: http to the agent endpoint, the step's run token as the bearer"):
    assertEquals(
      ClaudeCodeRuntime
        .mcpConfig(
          AiRuntime.Step.Mcp(
            AiRuntime.Step.Mcp.Server("histmersion"),
            Http.Url("http://127.0.0.1:18000/mcp/agent"),
            AiRuntime.Step.Mcp.Token("hmrt_9")
          )
        )
        .render,
      """{"mcpServers":{"histmersion":{"type":"http","url":"http://127.0.0.1:18000/mcp/agent","headers":{"Authorization":"Bearer hmrt_9"}}}}"""
    )

  test("the schema handed to --json-schema carries no 2020-12 marker (Claude Code validates draft-07)"):
    val shown = ClaudeCodeRuntime.schema(
      AiTurn.Request.Answer(
        AiTurn.Request.Answer.Schema(
          """{"$schema":"https://json-schema.org/draft/2020-12/schema","type":"object","properties":{"citekey":{"type":"string"},"title":{"type":"string"}}}"""
        ),
        None
      )
    )
    assert(!shown.contains("$schema"), shown)
    assert(shown.contains("\"citekey\"") && shown.contains("\"title\""), shown)

  test("parse: the trace (text, tool call, tool result), the typed answer, usage with cache tokens counted as input"):
    val stream = ClaudeStream.parse(Vector(Init, "not json", Turn1, Tool1, Turn2, Success), "histmersion")
    assertEquals(stream.model, Some(AiTurn.ServedBy("claude-sonnet-4-5")))
    assertEquals(
      stream.conversation,
      Vector(
        AiMessage.Assistant(
          AiMessage.Text("Looking it up."),
          Vector(
            AiTool
              .Call(AiTool.Call.Id("toolu_1"), AiTool.Name("get_source"), AiTool.Call.Input("""{"citekey":"x2020"}"""))
          )
        ),
        AiMessage.ToolResult(AiTool.Call.Id("toolu_1"), AiTool.Name("get_source"), AiMessage.Text("# X 2020")),
        AiMessage.Assistant(AiMessage.Text("Done."), Vector.empty)
      )
    )
    assertEquals(stream.usage, usage(input = 450L, output = 20L, read = 300L, written = 50L))
    assertEquals(stream.mcp, None)
    val ran = answered(stream)
    assertEquals(
      ran.map(_.answer),
      Right(Some(AiRuntime.Ran.Answer("""{"citekey":"x2020","title":"X","year":2020}""")))
    )
    assertEquals(ran.map(_.finish), Right(AiRuntime.Finish.Answered))
    assertEquals(ran.map(_.turns), Right(AiRuntime.Ran.Turns(2)))
    assertEquals(ran.map(_.conversation.size), Right(4))

  test("parse: of two result events (a backgrounded subagent) the LAST is the answer"):
    val interim = Success
      .replace(""""structured_output":{"citekey":"x2020","title":"X","year":2020}""", """"structured_output":null""")
      .replace("\"result\":\"Done.\"", "\"result\":\"working on it\"")
    assertEquals(
      answered(ClaudeStream.parse(Vector(Init, interim, Success), "histmersion")).map(_.answer),
      Right(Some(AiRuntime.Ran.Answer("""{"citekey":"x2020","title":"X","year":2020}""")))
    )

  test("result: a JSON answer written as text (no structured_output) is still the answer"):
    val fenced = Success
      .replace(""""structured_output":{"citekey":"x2020","title":"X","year":2020}""", """"structured_output":null""")
      .replace(
        "\"result\":\"Done.\"",
        "\"result\":\"Here it is:\\n```json\\n{\\\"citekey\\\":\\\"x2020\\\",\\\"title\\\":\\\"X\\\",\\\"year\\\":2020}\\n```\""
      )
    assertEquals(
      answered(ClaudeStream.parse(Vector(Init, fenced), "histmersion")).map(_.answer),
      Right(Some(AiRuntime.Ran.Answer("""{"citekey":"x2020","title":"X","year":2020}""")))
    )

  test("result: a step cut off by max turns is not rescued from its text"):
    val cut = Success
      .replace(""""structured_output":{"citekey":"x2020","title":"X","year":2020}""", """"structured_output":null""")
      .replace("\"subtype\":\"success\"", "\"subtype\":\"error_max_turns\"")
      .replace("\"result\":\"Done.\"", "\"result\":\"{\\\"citekey\\\":\\\"x2020\\\",\\\"title\\\":\\\"X\\\"}\"")
    val ran = answered(ClaudeStream.parse(Vector(Init, cut), "histmersion"))
    assertEquals(ran.map(_.answer), Right(None))
    assertEquals(ran.map(_.finish), Right(AiRuntime.Finish.TurnLimit))

  test("jsonInText: a fence wins, else first brace to last; prose and arrays are not answers"):
    assertEquals(ClaudeCodeRuntime.jsonInText("a\n```json\n{\"x\":1}\n```\nb {not}").map(_.render), Some("""{"x":1}"""))
    assertEquals(ClaudeCodeRuntime.jsonInText("so: {\"x\": {\"y\": 2}} done").map(_.render), Some("""{"x":{"y":2}}"""))
    assertEquals(ClaudeCodeRuntime.jsonInText("no json here"), None)
    assertEquals(ClaudeCodeRuntime.jsonInText("[1, 2]"), None)
    assertEquals(ClaudeCodeRuntime.jsonInText("{broken"), None)

  test("the quota-guard mod's abort (aborted_streaming, empty answer) ends the step as the plan's limit"):
    assertEquals(answered(ClaudeStream.parse(Vector(Init, Aborted), "histmersion")), Left(AiFailure.Limited(None)))
    assert(answered(ClaudeStream.parse(Vector(Success), "histmersion")).isRight)

  test("the plan's usage limit is told apart from an error, with its reset time when the CLI gives one"):
    val limit =
      """{"type":"result","subtype":"success","is_error":true,"num_turns":0,"result":"Claude AI usage limit reached|1759683600","usage":{}}"""
    assertEquals(
      answered(ClaudeStream.parse(Vector(limit), "histmersion")),
      Left(AiFailure.LimitedUntil(AiFailure.EpochSeconds(1759683600L)))
    )
    val other = limit.replace("Claude AI usage limit reached|1759683600", "API Error: 500")
    assert(answered(ClaudeStream.parse(Vector(other), "histmersion")).isRight, "an error is not a limit")

  test("a denied tool and an MCP server that did not connect are named in the failure"):
    val init = Init.replace("connected", "failed")
    val denied =
      """{"type":"result","subtype":"error_during_execution","is_error":true,"num_turns":1,"result":"","permission_denials":[{"tool_name":"mcp__histmersion__query"}],"usage":{}}"""
    answered(ClaudeStream.parse(Vector(init, denied), "histmersion")).map(_.finish) match
      case Right(AiRuntime.Finish.Failed(reason)) =>
        assert(
          reason.plain.contains("agent MCP server is failed") && reason.plain.contains("mcp__histmersion__query"),
          reason
        )
      case other => fail("not a failure", clues(other))

  test("the model that served: the modelUsage entry with the most output, every one with its own usage"):
    val two = Success.replace(
      """"modelUsage":{"claude-sonnet-4-5":{"inputTokens":100,"outputTokens":20,"cacheReadInputTokens":300,"cacheCreationInputTokens":50,"costUSD":0.0123}}""",
      """"modelUsage":{"claude-haiku-4-5":{"inputTokens":40,"outputTokens":3},"claude-haiku-5-5":{"inputTokens":60,"outputTokens":17}}"""
    )
    val stream = ClaudeStream.parse(Vector(Init, two), "histmersion")
    assertEquals(
      stream.model,
      Some(AiTurn.ServedBy("claude-haiku-5-5")),
      "not the first key, nor the init line's model"
    )
    assertEquals(stream.served.map(_.model.plain), Vector("claude-haiku-5-5", "claude-haiku-4-5"))
    assertEquals(stream.served.map(_.usage.output.plain), Vector(17L, 3L))
    assertEquals(stream.usage.output.plain, 20L)

  test("a program that printed no result says so, with the tail of what it wrote on stderr"):
    val ran = ClaudeCodeRuntime.answered(
      ClaudeStream.parse(Vector(Init), "histmersion"),
      AiRun.Ran(Vector.empty, AiRun.Ran.Exit(2), AiRun.Ran.Diagnostics("boom"), AiRun.Ran.Drained.Completely)
    )
    assertEquals(
      ran.map(_.finish),
      Right(AiRuntime.Finish.Failed(AiFailure.Reason("claude -p exited 2 without a result: boom")))
    )

object ClaudeCodeSuite:
  def offered: Vector[String] = Vector("get_source", "search")
  def known: Vector[String] = Vector("get_source", "search", "query", "passages", "neighbors")

  def settings: ClaudeCodeSettings = ClaudeCodeSettings(
    None,
    Vector.empty,
    ClaudeCodeSettings.ApiKey.Removed,
    ClaudeCodeSettings.Loopback.Only,
    ClaudeCodeSettings.SlashCommands.Loaded,
    Plugin.Failure.Seconds(30L),
    Vector.empty
  )

  def disabled: ClaudeCodeSettings = ClaudeCodeSettings(
    None,
    Vector.empty,
    ClaudeCodeSettings.ApiKey.Removed,
    ClaudeCodeSettings.Loopback.Only,
    ClaudeCodeSettings.SlashCommands.Disabled,
    Plugin.Failure.Seconds(30L),
    Vector.empty
  )

  def agent: ClaudeCodeRuntime.Launch = ClaudeCodeRuntime.Launch.Agent(
    plugin = ClaudeCodeRuntime.generated("claude-code/headless"),
    name = "article-skeptic",
    settings = ClaudeCodeRuntime.generated("claude-code/roles/article-skeptic/settings.json")
  )

  def text(value: String): AiRun.Argument = AiRun.Argument.Text(AiRun.Argument.Value.of(value))

  def step(tools: Vector[String], role: Option[String]): AiRuntime.Step = web(tools, role, Vector.empty)

  def web(tools: Vector[String], role: Option[String], builtins: Vector[AiRuntime.Step.Builtin]): AiRuntime.Step =
    AiRuntime.Step(
      AiTurn.Request.Model("sonnet"),
      AiTurn.Request.System("You are the skeptic."),
      AiMessage.Text("the prompt"),
      AiTurn.Request.Answer(AiTurn.Request.Answer.Schema("""{"type":"object"}"""), None),
      AiTurn.Request.MaxTokens(2048),
      AiTurn.Request.MaxIterations(4),
      role.map(AiRuntime.Step.Role.of),
      offered = tools.map(AiTool.Name.of),
      known = known.map(AiTool.Name.of),
      builtins = builtins,
      Some(
        AiRuntime.Step.Mcp(
          AiRuntime.Step.Mcp.Server("histmersion"),
          Http.Url("http://127.0.0.1:18000/mcp/agent"),
          AiRuntime.Step.Mcp.Token("hmrt_1")
        )
      ),
      Some(Http.Url("http://h/api/agents/quota/claude"))
    )

  def path(at: AiRun.Path): String = at match
    case AiRun.Path.Scratch(file)    => s"/t/${file.plain}"
    case AiRun.Path.Work             => "/t/work"
    case AiRun.Path.Generated(below) => s"/g/${below.plain.stripPrefix("claude-code/")}"
    case AiRun.Path.Setting(key)     => s"<${key.plain}>"

  def rendered(arguments: Vector[AiRun.Argument]): Vector[String] = arguments.map {
    case AiRun.Argument.Text(value) => value.plain
    case AiRun.Argument.At(at)      => path(at)
  }

  def applying(changes: Vector[AiRun.Change], start: Map[String, String]): Map[String, String] =
    changes.foldLeft(start) {
      case (env, AiRun.Change.Put(name, value)) => env.updated(name.plain, rendered(Vector(value)).mkString)
      case (env, AiRun.Change.Remove(name))     => env.removed(name.plain)
    }

  def usage(input: Long, output: Long, read: Long, written: Long): AiUsage =
    AiUsage(
      input = AiUsage.Tokens.of(input),
      output = AiUsage.Tokens.of(output),
      cacheRead = AiUsage.Tokens.of(read),
      cacheWrite = AiUsage.Tokens.of(written),
      reasoning = AiUsage.Tokens(0L)
    )

  def answered(stream: ClaudeStream): Either[AiFailure, AiRuntime.Ran] =
    ClaudeCodeRuntime.answered(
      stream,
      AiRun.Ran(Vector.empty, AiRun.Ran.Exit(0), AiRun.Ran.Diagnostics(""), AiRun.Ran.Drained.Completely)
    )

  val Init =
    """{"type":"system","subtype":"init","model":"claude-sonnet-4-5","apiKeySource":"none","mcp_servers":[{"name":"histmersion","status":"connected"}]}"""
  val Turn1 =
    """{"type":"assistant","message":{"id":"m1","content":[{"type":"text","text":"Looking it up."},{"type":"tool_use","id":"toolu_1","name":"mcp__histmersion__get_source","input":{"citekey":"x2020"}}],"usage":{"input_tokens":10,"output_tokens":5}},"parent_tool_use_id":null}"""
  val Tool1 =
    """{"type":"user","message":{"content":[{"type":"tool_result","tool_use_id":"toolu_1","content":[{"type":"text","text":"# X 2020"}]}]},"parent_tool_use_id":null}"""
  val Turn2 =
    """{"type":"assistant","message":{"id":"m2","content":[{"type":"text","text":"Done."}]},"parent_tool_use_id":null}"""
  val Success =
    """{"type":"result","subtype":"success","is_error":false,"num_turns":2,"result":"Done.","structured_output":{"citekey":"x2020","title":"X","year":2020},"total_cost_usd":0.0123,"usage":{"input_tokens":100,"output_tokens":20,"cache_read_input_tokens":300,"cache_creation_input_tokens":50},"modelUsage":{"claude-sonnet-4-5":{"inputTokens":100,"outputTokens":20,"cacheReadInputTokens":300,"cacheCreationInputTokens":50,"costUSD":0.0123}},"permission_denials":[]}"""
  val Aborted =
    """{"type":"result","subtype":"success","is_error":false,"result":"","num_turns":2,"stop_reason":"tool_use","terminal_reason":"aborted_streaming","usage":{"input_tokens":5,"output_tokens":1}}"""
