package com.histmersion
package plugins.aicli

import plugin.api.{AiCapabilities, AiFailure, AiProvider, AiRun, AiRuntime, AiTurn}

import scala.language.experimental.captureChecking

final class CodexRuntime(settings: CodexSettings) extends AiRuntime:
  def title: AiProvider.Title = AiProvider.Title("Codex (codex exec on your ChatGPT login)")

  override def capabilities: AiCapabilities =
    AiCapabilities(
      Set(
        AiCapabilities.Feature.StructuredOutput,
        AiCapabilities.Feature.VerbatimFailures,
        AiCapabilities.Feature.PersonalPlan
      )
    )

  def step(request: AiRuntime.Step, run: AiRun^): Either[AiFailure, AiRuntime.Ran] =
    for
      _ <- ArgvWord.step(CodexSettings.command, request)
      role <- request.role.toRight(CodexRuntime.roleless)
      _ <- Either.cond(run.exists(CodexRuntime.profile(settings.home, role)), (), CodexRuntime.unprofiled(role))
      _ <- run.write(
        CodexRuntime.schemaFile,
        AiRun.Content.of(OutputSchema.of(request.answer.schema.plain).json.strictSchema.render)
      )
      ran <- run
        .launch(
          AiRun.Launch(
            CodexSettings.command,
            CodexRuntime.argv(request, role),
            CodexRuntime.environment(settings, request),
            AiRun.Launch.Input.of(request.prompt.plain),
            settings.timeout
          )
        )
        .left
        .map(CodexRuntime.unlaunched)
      stream = CodexStream.parse(ran.lines.map(_.plain))
      last = run.read(CodexRuntime.lastFile).toOption.map(_.plain).filter(_.trim.nonEmpty).map(CliAnswer(_))
      answered <- CodexRuntime.answered(request, stream, last.orElse(stream.said), ran)
    yield answered

  override def plan(request: AiRuntime.Plan.Request, run: AiRun^): Either[AiFailure, AiRuntime.Plan] =
    run
      .converse(
        AiRun.Launch(
          CodexSettings.command,
          Vector(CodexRuntime.text("app-server")),
          CodexRuntime.appServerEnvironment(settings),
          AiRun.Launch.Input.of(CodexRateLimits.requests.map(_ + "\n").mkString),
          request.timeout
        ),
        line => CodexRateLimits.answers(line.plain)
      )
      .left
      .map(CodexRuntime.unlaunched)
      .flatMap(ran => CodexRuntime.read(ran))

  override def login(request: AiRuntime.Login.Request, run: AiRun^): Either[AiFailure, AiRuntime.Login] =
    val _ = request
    settings.home match
      case AiRun.Path.Generated(below) =>
        val auth = AiRun.Path.Generated(AiRun.Path.Below.of(s"${below.plain}/auth.json"))
        Right(
          if run.exists(auth) then AiRuntime.Login.Present(AiFailure.Reason("the runs' Codex home has a login"))
          else AiRuntime.Login.Missing(CodexRuntime.noLogin)
        )
      case AiRun.Path.Scratch(_) | AiRun.Path.Work | AiRun.Path.Setting(_) =>
        Left(
          AiFailure.Unsupported(
            AiFailure.Reason("the login of a Codex home a setting names is checked when the plan is read")
          )
        )

object CodexRuntime:
  def noLogin: AiFailure.Reason =
    AiFailure.Reason(
      "the runs' Codex home has no login — run `CODEX_HOME=<the runs' Codex home> codex login` once"
    )

  def appServerEnvironment(settings: CodexSettings): Vector[AiRun.Change] =
    Vector("OPENAI_API_KEY", "CODEX_API_KEY").map(name => AiRun.Change.Remove(AiRun.Change.Name.of(name))) :+
      put("CODEX_HOME", AiRun.Argument.At(settings.home))

  def read(ran: AiRun.Ran): Either[AiFailure, AiRuntime.Plan] =
    CodexRateLimits.answer(ran.lines.map(_.plain)) match
      case None =>
        Left(
          AiFailure.Unusable(
            CodexSettings.command,
            AiFailure.Reason.of(
              s"codex app-server exited ${ran.exit.plain} without answering account/rateLimits/read"
            )
          )
        )
      case Some(answer) =>
        ClaudeStream.field(answer, "result").filterNot(_.isNull) match
          case Some(result) => Right(CodexRateLimits(result).plan)
          case None         =>
            Left(
              AiFailure.Unusable(
                CodexSettings.command,
                AiFailure.Reason.of(
                  "account/rateLimits/read answered: " +
                    ClaudeStream.text(answer, "error", "message").getOrElse(answer.render).take(600)
                )
              )
            )

  def schemaFile: AiRun.File = AiRun.File("schema.json")

  def lastFile: AiRun.File = AiRun.File("last.txt")

  def profile(home: AiRun.Path, role: AiRuntime.Step.Role): AiRun.Path = home match
    case AiRun.Path.Generated(below) =>
      AiRun.Path.Generated(AiRun.Path.Below.of(s"${below.plain}/${role.plain}.config.toml"))
    case AiRun.Path.Scratch(_) | AiRun.Path.Work | AiRun.Path.Setting(_) => home

  def roleless: AiFailure =
    AiFailure.Unusable(CodexSettings.command, AiFailure.Reason("a codex step must run as an agent definition"))

  def unprofiled(role: AiRuntime.Step.Role): AiFailure =
    AiFailure.Unusable(
      CodexSettings.homeKey,
      AiFailure.Reason.of(s"no profile for ${role.plain} in the Codex home — run `histmersion agent generate`")
    )

  private def text(value: String): AiRun.Argument = AiRun.Argument.Text(AiRun.Argument.Value.of(value))

  def argv(request: AiRuntime.Step, role: AiRuntime.Step.Role): Vector[AiRun.Argument] =
    Vector("exec", "--json", "-p", role.plain, "-m", request.model.plain, "--output-schema").map(text) ++
      Vector(AiRun.Argument.At(AiRun.Path.Scratch(schemaFile)), text("--skip-git-repo-check"), text("-C")) ++
      Vector(AiRun.Argument.At(AiRun.Path.Work), text("-o"), AiRun.Argument.At(AiRun.Path.Scratch(lastFile))) :+
      text("-")

  private def put(name: String, value: AiRun.Argument): AiRun.Change =
    AiRun.Change.Put(AiRun.Change.Name.of(name), value)

  def environment(settings: CodexSettings, request: AiRuntime.Step): Vector[AiRun.Change] =
    (if settings.apiKey == CodexSettings.ApiKey.Removed then
       Vector("OPENAI_API_KEY", "CODEX_API_KEY").map(name => AiRun.Change.Remove(AiRun.Change.Name.of(name)))
     else Vector.empty) ++
      Vector(
        put("CODEX_HOME", AiRun.Argument.At(settings.home)),
        put("HISTMERSION_RUN_TOKEN", text(request.mcp.fold("none")(_.token.plain)))
      )

  def unlaunched(failure: AiFailure): AiFailure = failure match
    case AiFailure.Unlaunched(command, reason) =>
      AiFailure.Unlaunched(
        command,
        AiFailure.Reason.of(
          s"${reason.plain} — install the Codex CLI or set agents.providers.codex.command " +
            "(HISTMERSION_AGENTS_CODEX_COMMAND)"
        )
      )
    case AiFailure.Unset(_) | AiFailure.Unusable(_, _) | AiFailure.Unsupported(_) | AiFailure.Answered(_, _, _) |
        AiFailure.Unreadable(_, _) | AiFailure.Unreachable(_, _) | AiFailure.Ungranted(_) | AiFailure.Limited(_) |
        AiFailure.LimitedUntil(_) | AiFailure.UngrantedCommand(_) | AiFailure.Overran(_, _) | AiFailure.Charged(_, _) =>
      failure

  def answered(
      request: AiRuntime.Step,
      stream: CodexStream,
      said: Option[CliAnswer],
      ran: AiRun.Ran
  ): Either[AiFailure, AiRuntime.Ran] =
    if stream.error.exists(CliAnswer(_).saysLimit) then Left(AiFailure.Limited(None))
    else
      val finish = (said, stream.error) match
        case (_, Some(error)) => AiRuntime.Finish.Failed(AiFailure.Reason.of(s"codex exec: $error".take(600)))
        case (Some(_), None)  => AiRuntime.Finish.Answered
        case (None, None)     =>
          val tail = ran.diagnostics.plain
          AiRuntime.Finish.Failed(
            AiFailure.Reason.of(
              s"codex exec exited ${ran.exit.plain} without an answer" +
                (if tail.nonEmpty then s": ${tail.takeRight(600)}" else "")
            )
          )
      Right(
        AiRuntime.Ran(
          stream.conversation,
          said.flatMap(_.answer),
          said.map(answer => AiTurn.Text.of(answer.text)),
          finish,
          AiRuntime.Ran.Turns.of(stream.turns.max(1)),
          Vector(AiRuntime.Ran.Served(AiTurn.ServedBy.of(request.model.plain), stream.usage)),
          stream.usage
        )
      )
