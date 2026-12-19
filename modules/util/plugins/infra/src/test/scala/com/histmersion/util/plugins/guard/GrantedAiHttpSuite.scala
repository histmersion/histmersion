package com.histmersion
package util.plugins.guard

import domain.kernel.problem.Problems
import kernel.Secret
import plugin.api.{AiFailure, AiHttp, AiStop, AiTool, AiTurn, AiUsage, Credential, Http, Plugin, SecretVault, Settings}
import util.http.{Client, Http as Outbound, HttpProblem, Method, Request, Response, Status, Url}
import util.nonempty.NonEmptyVector
import util.plugins.{Grants, Keyring, PluginSet}
import util.storage.Content

import munit.FunSuite

import java.util.concurrent.atomic.AtomicReference

final class GrantedAiHttpSuite extends FunSuite:
  private val plugin = Plugin.Info.Id("zq-ai")
  private val endpoint = Settings.Key("agents.providers.zq.base-url")
  private val grants = Grants(
    Vector(Url.Host("api.zq.example")),
    Vector.empty,
    Vector.empty,
    Vector(Grants.Extension.AiProviders),
    endpoints = Vector(endpoint)
  )
  private val settings: Settings = new Settings:
    def text(key: Settings.Key) = Right(Option.when(key == endpoint)(Settings.Text("http://127.0.0.1:4321/zq")))
    def texts(key: Settings.Key) = Right(Vector.empty)
    def number(key: Settings.Key) = Right(None)
    def flag(key: Settings.Key) = Right(None)
    def credential(key: Settings.Key) = Right(None)
    def entries(key: Settings.Key) = Right(Vector.empty)

  private def keyring(held: Boolean): Keyring =
    val settled = Keyring(plugin)
    settled.settle(
      PluginSet(
        Vector.empty,
        Vector.empty,
        Vector.empty,
        if held then
          Map(PluginSet.Held(plugin, Credential.Setting("api-key")) -> Secret(SecretVault.Revealed("zq-key")))
        else Map.empty,
        Vector.empty
      )
    )
    settled

  private val key =
    Http.Header(Http.Header.Name("x-api-key"), Http.Header.Value.Hidden(Credential(Credential.Setting("api-key"))))

  private def wire(answer: Either[Problems, Response]): (Outbound, AtomicReference[Vector[Request]]) =
    val sent = AtomicReference(Vector.empty[Request])
    val outbound = Outbound.scripted(request =>
      val _ = sent.updateAndGet(_ :+ request)
      answer
    )
    (outbound, sent)

  private def posted(http: AiHttp, url: String): Either[AiFailure, AiHttp.Answer] =
    http.post(Http.Url.of(url), Vector(key), AiHttp.Body("{\"zq\":1}"), AiHttp.TimeoutSeconds(7L))

  test("a call to the host its endpoint setting names goes out as one POST, keyed, under the call's time"):
    val (outbound, sent) = wire(Right(Response(Status(500), Vector.empty, Content.utf8("zq failed"))))
    val answer = posted(GrantedAiHttp(grants, settings, keyring(held = true), outbound), "http://127.0.0.1:4321/zq/v1")
    assertEquals(answer.map(found => (found.status.plain, found.body.plain)), Right(500 -> "zq failed"))
    assertEquals(sent.get().map(_.method), Vector(Method.Post))
    assertEquals(sent.get().map(_.hidden.size), Vector(1))
    assertEquals(sent.get().map(_.timeout), Vector(Some(Client.Seconds(7L))))
    assertEquals(sent.get().map(_.protocol), Vector(Client.Protocol.Http1))
    assertEquals(sent.get().flatMap(_.body.map(_.text)), Vector("{\"zq\":1}"))

  test("the manifest's own hosts are reached too; any other host is refused unsent"):
    val (outbound, sent) = wire(Right(Response(Status(200), Vector.empty, Content.utf8("{}"))))
    val http = GrantedAiHttp(grants, settings, keyring(held = true), outbound)
    assert(posted(http, "https://api.zq.example/v1").isRight)
    assertEquals(
      posted(http, "https://elsewhere.example/v1"),
      Left(AiFailure.Ungranted(Http.Url("https://elsewhere.example/v1")))
    )
    assertEquals(sent.get().size, 1)

  test("a URL that is no http URL, and a key that did not resolve, send nothing"):
    val (outbound, sent) = wire(Right(Response(Status(200), Vector.empty, Content.utf8("{}"))))
    assertEquals(
      posted(GrantedAiHttp(grants, settings, keyring(held = true), outbound), "ftp://127.0.0.1:4321/zq"),
      Left(
        AiFailure.Unreachable(
          Http.Url("ftp://127.0.0.1:4321/zq"),
          AiFailure.Reason("not an http or https URL with a host")
        )
      )
    )
    assertEquals(
      posted(GrantedAiHttp(grants, settings, keyring(held = false), outbound), "http://127.0.0.1:4321/zq/v1"),
      Left(AiFailure.Unset(Settings.Key("api-key")))
    )
    assertEquals(sent.get(), Vector.empty)

  test("no answer in time is the call's failure, naming its time"):
    val url = Http.Url("http://127.0.0.1:4321/zq/v1")
    val (outbound, _) =
      wire(Left(NonEmptyVector.one(HttpProblem.TimedOut(Url.lift.rewrapped(url), Client.Seconds(7L)))))
    assertEquals(
      posted(GrantedAiHttp(grants, settings, keyring(held = true), outbound), "http://127.0.0.1:4321/zq/v1"),
      Left(AiFailure.Unreachable(url, AiFailure.Reason("no answer within 7 s")))
    )

  test("a turn with negative token counts or an unnamed tool call is the plugin's defect"):
    def turn(tokens: Long, tool: String): Either[AiFailure, AiTurn] =
      Right(
        AiTurn(
          None,
          Vector(AiTool.Call(AiTool.Call.Id("c1"), AiTool.Name.of(tool), AiTool.Call.Input("{}"))),
          AiStop.ToolUse,
          Some(
            AiUsage(
              input = AiUsage.Tokens.of(tokens),
              output = AiUsage.Tokens(1L),
              cacheRead = AiUsage.Tokens(0L),
              cacheWrite = AiUsage.Tokens(0L),
              reasoning = AiUsage.Tokens(0L)
            )
          ),
          None
        )
      )
    assertEquals(
      AiCall.checked(turn(tokens = -1L, tool = "search")),
      Left(Plugin.Failure.Invalid(Plugin.Failure.Field("usage")))
    )
    assertEquals(
      AiCall.checked(turn(tokens = 1L, tool = " ")),
      Left(Plugin.Failure.Invalid(Plugin.Failure.Field("toolCalls")))
    )
    assertEquals(AiCall.checked(turn(tokens = 1L, tool = "search")), Right(turn(tokens = 1L, tool = "search")))
