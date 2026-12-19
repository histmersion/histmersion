package com.histmersion
package plugins.aihttp

import plugin.api.{AiCapabilities, AiFailure, AiTurn, Http, Json, Plugin, Registry, Settings}
import util.plugins.PluginSet

import munit.FunSuite

import java.util.ServiceLoader

import scala.jdk.CollectionConverters.*

final class AiHttpPluginsKitSuite extends FunSuite:
  private val kit = AiKit(getClass.getClassLoader)
  private val providers: List[String] = List("anthropic", "openai", "local")

  private def model: AiTurn.Request.Model = AiTurn.Request.Model("a-model")

  providers.foreach { provider =>
    test(s"ai-$provider loads from the class path with the host's settings and registers its provider"):
      val answer = kit.run(plugin = s"ai-$provider", host = AiKit.providers(1, keyed = true, ""))(harness =>
        (harness.status, harness.ai(Registry.Id.of(provider)).flatMap(_.describe).map(_.capabilities))
      )
      assertEquals(
        answer,
        Right(
          PluginSet.Status.Registered -> Right(
            AiCapabilities(
              Set(
                AiCapabilities.Feature.Tools,
                AiCapabilities.Feature.StructuredOutput,
                AiCapabilities.Feature.IterationMarkers,
                AiCapabilities.Feature.VerbatimFailures
              )
            )
          )
        )
      )
  }

  test("a provider plugin owns no setting: a base URL in its own block keeps it from registering"):
    val answer = kit.run(
      plugin = "ai-anthropic",
      host = AiKit.providers(1, keyed = true, ""),
      block = "base-url = \"http://127.0.0.1:1\""
    )(_.status)
    answer match
      case Right(PluginSet.Status.Failed(problems)) =>
        assertEquals(
          problems.toVector,
          Vector(PluginSet.Problem.UnknownSetting(Plugin.Info.Id("ai-anthropic"), Settings.Key("base-url")))
        )
      case other => fail(other.toString)

  test("without a key the hosted providers refuse every model, naming the setting; a local server needs none"):
    val checked = providers.map(provider =>
      provider -> kit
        .run(plugin = s"ai-$provider", host = AiKit.providers(1, keyed = false, ""))(
          _.ai(Registry.Id.of(provider)).flatMap(_.check(model))
        )
    )
    assertEquals(
      checked,
      List(
        "anthropic" -> Right(Right(Left(AiFailure.Unset(Settings.Key("agents.providers.anthropic.api-key"))))),
        "openai" -> Right(Right(Left(AiFailure.Unset(Settings.Key("agents.providers.openai.api-key"))))),
        "local" -> Right(Right(Right(())))
      )
    )

  test("a base URL that cannot be sent to is refused by the check, before a model is chosen"):
    Vector("http://127.0.0.1:port/x", "not a url", "ftp://127.0.0.1/x", "/v1").foreach { written =>
      val checked = kit.run(
        plugin = "ai-anthropic",
        host = AiKit.providers(1, keyed = true, s"histmersion.agents.providers.anthropic.base-url = \"$written\"")
      )(_.ai(Registry.Id("anthropic")).flatMap(_.check(model)))
      checked match
        case Right(Right(Left(AiFailure.Unusable(setting, _)))) =>
          assertEquals(setting, Settings.Key("agents.providers.anthropic.base-url"), written)
        case other => fail(s"$written: ${other.toString}")
    }

  test("a request to an unreachable server is the provider's failure, naming the URL; nothing hangs"):
    val turned = kit.run(
      plugin = "ai-local",
      host =
        AiKit.providers(1, keyed = true, "histmersion.agents.providers.local.base-url = \"http://127.0.0.1:1/v1\""),
      mode = kit.live
    )(
      _.turn(
        Registry.Id("local"),
        AiTurn.Request(
          model,
          AiTurn.Request.System("s"),
          Vector.empty,
          Vector.empty,
          None,
          AiTurn.Request.MaxTokens(10),
          AiTurn.Request.Iteration(1),
          AiTurn.Request.MaxIterations(1)
        )
      )
    )
    assertEquals(
      turned,
      Right(
        Right(
          Left(
            AiFailure.Unreachable(Http.Url("http://127.0.0.1:1/v1/chat/completions"), AiFailure.Reason("no connection"))
          )
        )
      )
    )

  test("exactly the three providers are discoverable, their native constructors reachable, their defaults on"):
    val found = ServiceLoader
      .load(classOf[Plugin], getClass.getClassLoader)
      .iterator
      .asScala
      .toVector
      .filter(_.info.id.plain.startsWith("ai-"))
    assertEquals(found.map(_.info.id.plain).sorted.toList, providers.map("ai-" + _).sorted)
    val metadata = kit.resource("META-INF/native-image/com.histmersion/plugins-ai-http/reachability-metadata.json")
    val reflected = Json
      .parse(metadata)
      .toOption
      .flatMap(_.asObject)
      .flatMap(_("reflection"))
      .flatMap(_.asArray)
      .getOrElse(fail("no reflection entries"))
      .flatMap(entry => entry.asObject.flatMap(_("type")).flatMap(_.asString))
    found.foreach(plugin => assert(reflected.contains(plugin.getClass.getName), plugin.getClass.getName))
    providers.foreach(provider =>
      assert(kit.resource(s"META-INF/histmersion/plugins/ai-$provider.conf").contains("enabled = true"), provider)
    )
