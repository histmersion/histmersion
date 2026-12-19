package com.histmersion.fixtures.helloai

import com.histmersion.plugin.api.{
  AiCapabilities,
  AiCheck,
  AiFailure,
  AiHttp,
  AiMessage,
  AiProvider,
  AiStop,
  AiTool,
  AiTurn,
  AiUsage,
  Log,
  Plugin,
  Registry,
  Settings
}

final class HelloAiPlugin extends Plugin:
  def info: Plugin.Info = Plugin.Info(Plugin.Info.Id("hello-ai"), Plugin.Info.Version("0.1.0"), Plugin.Spi.current)

  def register(settings: Settings, context: Plugin.Context): Either[Plugin.Failure, Unit] =
    for
      name <- settings.text(Settings.Key("name"))
      answer <- settings.text(Settings.Key("answer"))
      tool <- settings.text(Settings.Key("tool"))
      input <- settings.text(Settings.Key("input"))
      token <- settings.credential(Settings.Key("token"))
      personal <- settings.flag(Settings.Key("personal"))
      script = HelloAiPlugin.Script(
        answer = answer.map(_.plain).filter(_.nonEmpty),
        tool = tool.map(_.plain).filter(_.nonEmpty),
        input = input.fold("{}")(_.plain),
        tokened = token.isDefined,
        personal = personal.exists(_.plain)
      )
      _ = context.log.info(
        Log.Line.of(s"hello-ai: ${if script.answer.isDefined then "a scripted reply" else "no scripted reply"}")
      )
      _ <- context.aiProviders.add(Registry.Id.of(name.fold("hello-ai")(_.plain)), HelloAiPlugin.Scripted(script))
    yield ()

object HelloAiPlugin:
  final case class Script(
      answer: Option[String],
      tool: Option[String],
      input: String,
      tokened: Boolean,
      personal: Boolean
  )

  final class Scripted(script: Script) extends AiProvider:
    def title: AiProvider.Title = AiProvider.Title("Hello AI (scripted test provider)")

    override def description: AiProvider.Description =
      AiProvider.Description("answers from its settings; calls no model")

    override def capabilities: AiCapabilities =
      AiCapabilities(
        if script.personal then Set(AiCapabilities.Feature.Tools, AiCapabilities.Feature.PersonalPlan)
        else Set(AiCapabilities.Feature.Tools)
      )

    override def check(model: AiTurn.Request.Model): Either[AiFailure, Unit] =
      Either.cond(
        model.plain != "broken",
        (),
        AiFailure.Unsupported(AiFailure.Reason("the model 'broken' cannot be built (a test of the check)"))
      )

    override def models(http: AiHttp): Either[AiFailure, Vector[AiTurn.Request.Model]] =
      Right(Vector(AiTurn.Request.Model("echo"), AiTurn.Request.Model("limited")))

    override def doctor(reach: AiCheck.Reach, http: AiHttp): Vector[AiCheck] =
      Vector(
        AiCheck(
          AiCheck.Name("script"),
          if script.answer.isDefined then AiCheck.Level.Ok else AiCheck.Level.Warn,
          AiCheck.Detail.of(if script.answer.isDefined then "a scripted reply" else "no scripted reply")
        ),
        AiCheck(
          AiCheck.Name("token"),
          AiCheck.Level.Ok,
          AiCheck.Detail.of(if script.tokened then "given (never shown)" else "none asked")
        )
      )

    def turn(request: AiTurn.Request, http: AiHttp): Either[AiFailure, AiTurn] =
      val usage = Some(
        AiUsage(
          input = AiUsage.Tokens(100L),
          output = AiUsage.Tokens(20L),
          cacheRead = AiUsage.Tokens(0L),
          cacheWrite = AiUsage.Tokens(0L),
          reasoning = AiUsage.Tokens(0L)
        )
      )
      val served = Some(AiTurn.ServedBy.of(s"${request.model.plain}-scripted"))
      if request.model.plain == "limited" then Left(AiFailure.Limited(None))
      else
        script.answer match
          case None         => Left(AiFailure.Unsupported(AiFailure.Reason("no scripted reply for this step")))
          case Some(answer) =>
            val answered = request.messages.exists {
              case AiMessage.ToolResult(_, _, _)                 => true
              case AiMessage.User(_) | AiMessage.Assistant(_, _) => false
            }
            script.tool.filter(name => !answered && request.tools.exists(_.name.plain == name)) match
              case Some(name) =>
                Right(
                  AiTurn(
                    None,
                    Vector(
                      AiTool.Call(AiTool.Call.Id("hello-1"), AiTool.Name.of(name), AiTool.Call.Input.of(script.input))
                    ),
                    AiStop.ToolUse,
                    usage,
                    served
                  )
                )
              case None => Right(AiTurn(Some(AiTurn.Text.of(answer)), Vector.empty, AiStop.EndTurn, usage, served))
