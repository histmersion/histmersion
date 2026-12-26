package com.histmersion
package plugins.aicli

import plugin.api.{AiCapabilities, AiFailure, AiProvider, AiRun, AiRuntime, AiTurn}

import scala.language.experimental.captureChecking

final class OpencodeRuntime(settings: OpencodeSettings) extends AiRuntime:
  def title: AiProvider.Title = AiProvider.Title("opencode (opencode run on its own logins)")

  override def capabilities: AiCapabilities =
    AiCapabilities(
      Set(AiCapabilities.Feature.VerbatimFailures) ++
        Option.when(settings.login == OpencodeSettings.Login.Chatgpt)(AiCapabilities.Feature.PersonalPlan)
    )

  def step(request: AiRuntime.Step, run: AiRun^): Either[AiFailure, AiRuntime.Ran] =
    for
      _ <- ArgvWord.step(OpencodeSettings.command, request)
      _ <- Either.cond(request.model.plain.contains('/'), (), OpencodeRuntime.unshaped(request.model))
      role <- request.role.toRight(OpencodeRuntime.roleless)
      _ <- Either.cond(run.exists(OpencodeRuntime.agent(role)), (), OpencodeRuntime.ungenerated(role))
      ran <- run
        .launch(
          AiRun.Launch(
            OpencodeSettings.command,
            OpencodeRuntime.argv(request, role),
            OpencodeRuntime.environment(request),
            AiRun.Launch.Input.of(request.prompt.plain + OpencodeRuntime.schemaNote(request.answer)),
            settings.timeout
          )
        )
        .left
        .map(OpencodeRuntime.unlaunched)
      stream = OpencodeStream.parse(ran.lines.map(_.plain), ClaudeCodeRuntime.server(request))
      answered <- OpencodeRuntime.answered(request, stream, ran)
    yield answered

object OpencodeRuntime:
  def generated(path: String): AiRun.Path = AiRun.Path.Generated(AiRun.Path.Below.of(s"opencode/$path"))

  def agent(role: AiRuntime.Step.Role): AiRun.Path = generated(s"config/agents/${role.plain}.md")

  def unshaped(model: AiTurn.Request.Model): AiFailure =
    AiFailure.Unusable(
      OpencodeSettings.command,
      AiFailure.Reason.of(s"opencode:${model.plain} names no provider: an opencode model is <provider>/<model>")
    )

  def roleless: AiFailure =
    AiFailure.Unusable(OpencodeSettings.command, AiFailure.Reason("an opencode step must run as an agent definition"))

  def ungenerated(role: AiRuntime.Step.Role): AiFailure =
    AiFailure.Unusable(
      OpencodeSettings.command,
      AiFailure.Reason.of(s"no generated opencode agent ${role.plain} — run `histmersion agent generate`")
    )

  def schemaNote(answer: AiTurn.Request.Answer): String =
    "\n\nReply with ONE JSON object that matches this JSON Schema, and nothing else:\n" +
      OutputSchema.of(answer.schema.plain).render

  private def text(value: String): AiRun.Argument = AiRun.Argument.Text(AiRun.Argument.Value.of(value))

  def argv(request: AiRuntime.Step, role: AiRuntime.Step.Role): Vector[AiRun.Argument] =
    Vector("run", "--agent", role.plain, "--format", "json", "-m", request.model.plain, "--dir").map(text) :+
      AiRun.Argument.At(AiRun.Path.Work)

  private def put(name: String, value: AiRun.Argument): AiRun.Change =
    AiRun.Change.Put(AiRun.Change.Name.of(name), value)

  def environment(request: AiRuntime.Step): Vector[AiRun.Change] =
    Vector(
      put("XDG_CONFIG_HOME", AiRun.Argument.At(generated("xdg"))),
      put("OPENCODE_CONFIG_DIR", AiRun.Argument.At(generated("config"))),
      put("OPENCODE_DISABLE_CLAUDE_CODE", text("1")),
      put("OPENCODE_DISABLE_AUTOUPDATE", text("1")),
      put("HISTMERSION_RUN_TOKEN", text(request.mcp.fold("none")(_.token.plain)))
    )

  def unlaunched(failure: AiFailure): AiFailure = failure match
    case AiFailure.Unlaunched(command, reason) =>
      AiFailure.Unlaunched(
        command,
        AiFailure.Reason.of(
          s"${reason.plain} — install opencode or set agents.providers.opencode.command " +
            "(HISTMERSION_AGENTS_OPENCODE_COMMAND)"
        )
      )
    case AiFailure.Unset(_) | AiFailure.Unusable(_, _) | AiFailure.Unsupported(_) | AiFailure.Answered(_, _, _) |
        AiFailure.Unreadable(_, _) | AiFailure.Unreachable(_, _) | AiFailure.Ungranted(_) | AiFailure.Limited(_) |
        AiFailure.LimitedUntil(_) | AiFailure.UngrantedCommand(_) | AiFailure.Overran(_, _) | AiFailure.Charged(_, _) =>
      failure

  def answered(request: AiRuntime.Step, stream: OpencodeStream, ran: AiRun.Ran): Either[AiFailure, AiRuntime.Ran] =
    if stream.error.exists(CliAnswer(_).saysLimit) then Left(AiFailure.Limited(None))
    else
      val finish = (stream.said, stream.error) match
        case (_, Some(error)) => AiRuntime.Finish.Failed(AiFailure.Reason.of(s"opencode run: $error".take(600)))
        case (Some(_), None)  => AiRuntime.Finish.Answered
        case (None, None)     =>
          val tail = ran.diagnostics.plain
          AiRuntime.Finish.Failed(
            AiFailure.Reason.of(
              s"opencode run exited ${ran.exit.plain} without an answer" +
                (if tail.nonEmpty then s": ${tail.takeRight(600)}" else "")
            )
          )
      Right(
        AiRuntime.Ran(
          stream.conversation,
          stream.said.flatMap(_.answer),
          stream.said.map(answer => AiTurn.Text.of(answer.text)),
          finish,
          AiRuntime.Ran.Turns.of(stream.turns.max(1)),
          Vector(AiRuntime.Ran.Served(AiTurn.ServedBy.of(request.model.plain), stream.usage)),
          stream.usage
        )
      )
