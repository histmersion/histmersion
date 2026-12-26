package com.histmersion
package plugins.aicli

import plugin.api.{AiCapabilities, AiFailure, AiMessage, AiProvider, AiRun, AiRuntime, AiTurn, Json, Plugin}

import java.util.Locale

import scala.language.experimental.captureChecking

final class ClaudeCodeRuntime(settings: ClaudeCodeSettings) extends AiRuntime:
  def title: AiProvider.Title = AiProvider.Title("Claude Code (claude -p on your login)")

  override def capabilities: AiCapabilities =
    AiCapabilities(
      Set(AiCapabilities.Feature.StructuredOutput, AiCapabilities.Feature.VerbatimFailures) ++
        Option.when(settings.loopback == ClaudeCodeSettings.Loopback.Only)(AiCapabilities.Feature.PersonalPlan)
    )

  def step(request: AiRuntime.Step, run: AiRun^): Either[AiFailure, AiRuntime.Ran] =
    val mcp = request.mcp.filter(_ => request.offered.nonEmpty)
    for
      _ <- ArgvWord.step(ClaudeCodeSettings.command, request)
      _ <- mcp.fold(Right(()))(server =>
        run.write(ClaudeCodeRuntime.mcpFile, AiRun.Content.of(ClaudeCodeRuntime.mcpConfig(server).render))
      )
      launch <- launched(request, run)
      ran <- run
        .launch(
          AiRun.Launch(
            ClaudeCodeSettings.command,
            ClaudeCodeRuntime.argv(settings, request, launch, mcp.map(_ => ClaudeCodeRuntime.mcpPath)),
            ClaudeCodeRuntime.environment(settings, request),
            AiRun.Launch.Input.of(request.prompt.plain),
            settings.timeout
          )
        )
        .left
        .map(ClaudeCodeRuntime.unlaunched)
      stream = ClaudeStream.parse(ran.lines.map(_.plain), ClaudeCodeRuntime.server(request))
      answered <- ClaudeCodeRuntime.answered(stream, ran)
    yield answered

  override def plan(request: AiRuntime.Plan.Request, run: AiRun^): Either[AiFailure, AiRuntime.Plan] =
    ArgvWord
      .model(ClaudeCodeSettings.command, request.model)
      .flatMap(_ =>
        run
          .launch(
            AiRun.Launch(
              ClaudeCodeSettings.command,
              ClaudeCodeRuntime.probeArgv(settings, request.model),
              ClaudeCodeRuntime.probeEnvironment(settings, request.maxTokens),
              ClaudeCodeRuntime.probePrompt,
              request.timeout
            )
          )
          .left
          .map(ClaudeCodeRuntime.unlaunched)
      )
      .flatMap(ran => ClaudeCodeRuntime.probed(ClaudeStream.parse(ran.lines.map(_.plain), ""), ran))

  override def login(request: AiRuntime.Login.Request, run: AiRun^): Either[AiFailure, AiRuntime.Login] =
    run
      .launch(
        AiRun.Launch(
          ClaudeCodeSettings.command,
          ClaudeLogin.arguments,
          ClaudeLogin.environment(settings),
          AiRun.Launch.Input(""),
          request.timeout
        )
      )
      .left
      .map(ClaudeCodeRuntime.unlaunched)
      .flatMap(ran => ClaudeLogin.read(ran, settings.useApiKey))

  private def launched(request: AiRuntime.Step, run: AiRun^): Either[AiFailure, ClaudeCodeRuntime.Launch] =
    val generated = request.role.flatMap { role =>
      val agent = ClaudeCodeRuntime.generated(s"claude-code/headless/agents/${role.plain}.md")
      val roleSettings = ClaudeCodeRuntime.generated(s"claude-code/roles/${role.plain}/settings.json")
      Option.when(run.exists(agent) && run.exists(roleSettings))(
        ClaudeCodeRuntime.Launch.Agent(
          plugin = ClaudeCodeRuntime.generated("claude-code/headless"),
          name = role.plain,
          settings = roleSettings
        )
      )
    }
    generated match
      case Some(agent) => Right(agent)
      case None        =>
        run
          .write(ClaudeCodeRuntime.systemFile, AiRun.Content.of(request.system.plain))
          .map(_ => ClaudeCodeRuntime.Launch.SystemPrompt(AiRun.Path.Scratch(ClaudeCodeRuntime.systemFile)))

object ClaudeCodeRuntime:
  enum Launch derives CanEqual:
    case Agent(plugin: AiRun.Path, name: String, settings: AiRun.Path)
    case SystemPrompt(file: AiRun.Path)

  def mcpFile: AiRun.File = AiRun.File("mcp.json")

  def mcpPath: AiRun.Path = AiRun.Path.Scratch(mcpFile)

  def systemFile: AiRun.File = AiRun.File("system.md")

  def headlessPlugin: String = "histmersion-agents"

  def answerTool: String = "StructuredOutput"

  def defaultServer: String = "histmersion"

  def generated(path: String): AiRun.Path = AiRun.Path.Generated(AiRun.Path.Below.of(path))

  def server(request: AiRuntime.Step): String = request.mcp.fold(defaultServer)(_.server.plain)

  def toolId(server: String, tool: String): String = s"mcp__${server}__$tool"

  def mcpConfig(mcp: AiRuntime.Step.Mcp): Json =
    Json.obj(
      Vector(
        "mcpServers" -> Json.obj(
          Vector(
            mcp.server.plain -> Json.obj(
              Vector(
                "type" -> Json.string("http"),
                "url" -> Json.string(mcp.url.plain),
                "headers" -> Json.obj(Vector("Authorization" -> Json.string(s"Bearer ${mcp.token.plain}")))
              )
            )
          )
        )
      )
    )

  def schema(answer: AiTurn.Request.Answer): String =
    Json
      .parse(answer.schema.plain)
      .toOption
      .flatMap(json => json.asObject.map(fields => Json.obj(fields.fields.filterNot(_._1 == "$schema"))))
      .fold(answer.schema.plain)(_.render)

  def turns(request: AiRuntime.Step): Int = request.maxTurns.plain.max(1) + 1

  private def text(value: String): AiRun.Argument = AiRun.Argument.Text(AiRun.Argument.Value.of(value))

  def argv(
      settings: ClaudeCodeSettings,
      request: AiRuntime.Step,
      launch: Launch,
      mcp: Option[AiRun.Path]
  ): Vector[AiRun.Argument] =
    val server = ClaudeCodeRuntime.server(request)
    val offered = request.offered.map(tool => toolId(server = server, tool = tool.plain))
    val denied =
      request.known.filterNot(request.offered.contains).map(tool => toolId(server = server, tool = tool.plain))
    val builtins = request.builtins.map(_.plain)
    val how = launch match
      case Launch.Agent(plugin, name, roleSettings) =>
        Vector(
          text("--plugin-dir"),
          AiRun.Argument.At(plugin),
          text("--agent"),
          text(s"$headlessPlugin:$name"),
          text("--settings"),
          AiRun.Argument.At(roleSettings)
        )
      case Launch.SystemPrompt(file) => Vector(text("--system-prompt-file"), AiRun.Argument.At(file))
    Vector(
      "-p",
      "--output-format",
      "stream-json",
      "--verbose",
      "--model",
      request.model.plain,
      "--max-turns",
      turns(request).toString,
      "--no-session-persistence",
      "--setting-sources",
      ""
    ).map(text) ++
      Option.when(settings.slashCommands == ClaudeCodeSettings.SlashCommands.Disabled)(
        text("--disable-slash-commands")
      ) ++
      how ++
      Vector(
        "--json-schema",
        schema(request.answer),
        "--tools",
        builtins.mkString(","),
        "--strict-mcp-config",
        "--permission-mode",
        "dontAsk"
      ).map(text) ++
      mcp.toVector.flatMap(file => Vector(text("--mcp-config"), AiRun.Argument.At(file))) ++
      Vector(text("--allowedTools"), text((offered ++ builtins :+ answerTool).mkString(","))) ++
      Option
        .when(mcp.nonEmpty && denied.nonEmpty)(Vector(text("--disallowedTools"), text(denied.mkString(","))))
        .toVector
        .flatten ++
      settings.extraArgs.map(text)

  def probePrompt: AiRun.Launch.Input = AiRun.Launch.Input.of("quota")

  def probed(stream: ClaudeStream, ran: AiRun.Ran): Either[AiFailure, AiRuntime.Plan] =
    if stream.windows.nonEmpty then Right(AiRuntime.Plan(stream.windows, None, None))
    else
      stream.result.flatMap(usageLimit).flatMap(ClaudeRateLimit.reached) match
        case Some(spent) => Right(AiRuntime.Plan(Vector(spent), None, None))
        case None        =>
          val said = stream.result
            .map(result => (result.said +: result.errors).filter(_.nonEmpty).mkString("; "))
            .filter(_.nonEmpty)
            .orElse(Option(ran.diagnostics.plain.trim).filter(_.nonEmpty))
          Left(
            AiFailure.Unusable(
              ClaudeCodeSettings.command,
              AiFailure.Reason.of(
                s"the plan probe exited ${ran.exit.plain} without a reading" + said.fold("")(text =>
                  s": ${text.take(600)}"
                )
              )
            )
          )

  def probeArgv(settings: ClaudeCodeSettings, model: AiTurn.Request.Model): Vector[AiRun.Argument] =
    Vector(
      "-p",
      "--output-format",
      "stream-json",
      "--verbose",
      "--model",
      model.plain,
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
    ).map(text) ++ settings.extraArgs.map(text)

  def probeEnvironment(settings: ClaudeCodeSettings, maxTokens: AiTurn.Request.MaxTokens): Vector[AiRun.Change] =
    settings.env ++
      (if settings.useApiKey == ClaudeCodeSettings.ApiKey.Removed then
         Vector(removed("ANTHROPIC_API_KEY"), removed("ANTHROPIC_AUTH_TOKEN"))
       else Vector.empty) ++
      settings.configDir.toVector.map(_ =>
        put("CLAUDE_CONFIG_DIR", AiRun.Argument.At(AiRun.Path.Setting(ClaudeCodeSettings.configDirKey)))
      ) ++
      Vector(
        put("CLAUDE_CODE_MAX_OUTPUT_TOKENS", text(maxTokens.plain.max(1).toString)),
        put("DISABLE_AUTOUPDATER", text("1")),
        put("ENABLE_CLAUDEAI_MCP_SERVERS", text("false")),
        removed("HISTMERSION_QUOTA_URL"),
        removed("HISTMERSION_RUN_TOKEN")
      )

  private def put(name: String, value: AiRun.Argument): AiRun.Change =
    AiRun.Change.Put(AiRun.Change.Name.of(name), value)

  private def removed(name: String): AiRun.Change = AiRun.Change.Remove(AiRun.Change.Name.of(name))

  def environment(settings: ClaudeCodeSettings, request: AiRuntime.Step): Vector[AiRun.Change] =
    settings.env ++
      (if settings.useApiKey == ClaudeCodeSettings.ApiKey.Removed then
         Vector(removed("ANTHROPIC_API_KEY"), removed("ANTHROPIC_AUTH_TOKEN"))
       else Vector.empty) ++
      settings.configDir.toVector.map(_ =>
        put("CLAUDE_CONFIG_DIR", AiRun.Argument.At(AiRun.Path.Setting(ClaudeCodeSettings.configDirKey)))
      ) ++
      Vector(
        put("CLAUDE_CODE_MAX_OUTPUT_TOKENS", text(request.maxTokens.plain.max(1).toString)),
        put("DISABLE_AUTOUPDATER", text("1")),
        put("ENABLE_CLAUDEAI_MCP_SERVERS", text("false"))
      ) ++
      request.quota.toVector.map(url => put("HISTMERSION_QUOTA_URL", text(url.plain))) ++
      request.mcp.toVector.map(server => put("HISTMERSION_RUN_TOKEN", text(server.token.plain)))

  def unlaunched(failure: AiFailure): AiFailure = failure match
    case AiFailure.Unlaunched(command, reason) =>
      AiFailure.Unlaunched(
        command,
        AiFailure.Reason.of(
          s"${reason.plain} — install Claude Code or set agents.providers.claude-code.command " +
            "(HISTMERSION_AGENTS_CLAUDE_COMMAND) to its absolute path"
        )
      )
    case AiFailure.Unset(_) | AiFailure.Unusable(_, _) | AiFailure.Unsupported(_) | AiFailure.Answered(_, _, _) |
        AiFailure.Unreadable(_, _) | AiFailure.Unreachable(_, _) | AiFailure.Ungranted(_) | AiFailure.Limited(_) |
        AiFailure.LimitedUntil(_) | AiFailure.UngrantedCommand(_) | AiFailure.Overran(_, _) | AiFailure.Charged(_, _) =>
      failure

  def usageLimit(result: ClaudeStream.Result): Option[AiFailure] =
    val all = (result.said +: result.errors).mkString(" ")
    val low = all.toLowerCase(Locale.ROOT)
    Option.when(
      result.outcome == ClaudeStream.Outcome.Error &&
        (low.contains("usage limit") || low.contains("limit reached") || low.contains("hit your limit"))
    ) {
      "\\|(\\d{9,11})".r
        .findFirstMatchIn(all)
        .flatMap(found => Option(found.group(1)).flatMap(_.toLongOption))
        .fold(AiFailure.Limited(None))(epoch => AiFailure.LimitedUntil(AiFailure.EpochSeconds.of(epoch)))
    }

  def abortedByGuard(result: ClaudeStream.Result): Boolean =
    result.terminal.contains("aborted_streaming") && result.said.trim.isEmpty && result.structured.isEmpty

  def jsonInText(answer: String): Option[Json] =
    val fenced =
      "(?s)```(?:json)?\\s*(\\{.*\\})\\s*```".r.findFirstMatchIn(answer).flatMap(found => Option(found.group(1)))
    val open = answer.indexOf('{')
    val close = answer.lastIndexOf('}')
    val braces = Option.when(open >= 0 && close > open)(answer.substring(open, close + 1))
    fenced.orElse(braces).flatMap(found => Json.parse(found).toOption).filter(_.asObject.isDefined)

  def answered(stream: ClaudeStream, ran: AiRun.Ran): Either[AiFailure, AiRuntime.Ran] =
    stream.result match
      case None =>
        val tail = ran.diagnostics.plain
        Right(
          finished(
            stream,
            AiRuntime.Finish.Failed(
              AiFailure.Reason.of(
                s"claude -p exited ${ran.exit.plain} without a result" + (if tail.nonEmpty then
                                                                            s": ${tail.takeRight(600)}"
                                                                          else "")
              )
            ),
            None,
            0
          )
        )
      case Some(result) =>
        usageLimit(result) match
          case Some(limit)                    => Left(limit)
          case None if abortedByGuard(result) => Left(AiFailure.Limited(None))
          case None                           =>
            val finish = result.subtype match
              case Some("success") if result.outcome == ClaudeStream.Outcome.Success => AiRuntime.Finish.Answered
              case Some("error_max_turns")                                           => AiRuntime.Finish.TurnLimit
              case Some("error_max_budget_usd")                                      => AiRuntime.Finish.BudgetLimit
              case other @ (Some(_) | None)                                          =>
                AiRuntime.Finish.Failed(
                  AiFailure.Reason.of(
                    ((result.text.toVector ++ other.toVector).filter(_.nonEmpty) ++ result.errors ++
                      stream.mcp.map(status => s"the agent MCP server is $status") ++
                      Option.when(result.denials.nonEmpty)(s"denied: ${result.denials.mkString(", ")}"))
                      .mkString("; ")
                      .take(600)
                  )
                )
            val structured = result.structured.orElse(
              Option.when(finish == AiRuntime.Finish.Answered)(jsonInText(result.said)).flatten
            )
            Right(finished(stream, finish, Some(result), result.turns).withAnswer(structured, result))

  private def finished(
      stream: ClaudeStream,
      finish: AiRuntime.Finish,
      result: Option[ClaudeStream.Result],
      turns: Int
  ): AiRuntime.Ran =
    AiRuntime.Ran(
      stream.conversation,
      None,
      result.flatMap(_.text).map(AiTurn.Text.of),
      finish,
      AiRuntime.Ran.Turns.of(turns.max(1)),
      if stream.served.nonEmpty then stream.served
      else stream.model.toVector.map(model => AiRuntime.Ran.Served(model, stream.usage)),
      stream.usage
    )

  extension (ran: AiRuntime.Ran)
    private def withAnswer(structured: Option[Json], result: ClaudeStream.Result): AiRuntime.Ran =
      val raw = structured.map(_.render)
      AiRuntime.Ran(
        ran.conversation ++ raw
          .filter(_ => result.structured.isDefined)
          .map(text => AiMessage.Assistant(AiMessage.Text.of(text), Vector.empty)),
        raw.map(AiRuntime.Ran.Answer.of),
        ran.said,
        ran.finish,
        ran.turns,
        ran.served,
        ran.usage
      )

  def info(id: String): Plugin.Info =
    Plugin.Info(Plugin.Info.Id.of(id), Plugin.Info.Version("0.1.0"), Plugin.Spi.current)
