package com.histmersion
package server.media
import com.histmersion.util.problem.{Legacy, Problem}

import com.histmersion.domain.media.imports.{BuiltinMedia, PluginCollection}

import com.histmersion.server.ServerPlugins

import com.histmersion.domain.CoreQuota
import com.histmersion.plugin.Plugin
import com.histmersion.pluginhost.{HttpAnswer, HttpTransport, Polite, Registries}

import com.histmersion.config.{AppConfig, MediaConfig}
import com.histmersion.plugin.MediaCollection
import org.ekrich.config.ConfigFactory

import scala.jdk.CollectionConverters.*
import com.histmersion.lint.{tolerated, LintRule}

final class FakeMediaHttp(route: String => Either[String, HttpAnswer]) extends HttpTransport:
  val requests = scala.collection.mutable.ListBuffer.empty[(String, Map[String, String])]
  @tolerated(LintRule.G44, "pending G44 (raw value only in the newtype's companion or at a lifted boundary)")
  @tolerated(LintRule.G60FromString, "pending G60 (problems built from cases, not text)")
  def get(
      url: HttpTransport.Url,
      headers: Map[CoreQuota.HeaderName, CoreQuota.HeaderValue]
  ): Either[Problem, HttpAnswer] =
    requests += url.value -> headers.map((k, v) => k.value -> v.value)
    route(url.value).left.map(m => Problem.Unclassified(Legacy.Text(m)))

object FakeMediaHttp:
  @tolerated(LintRule.G44, "pending G44 (raw value only in the newtype's companion or at a lifted boundary)")
  private def answer(code: Int, headers: Map[String, String], body: Array[Byte]): Either[String, HttpAnswer] =
    Right(
      HttpAnswer(
        HttpAnswer.Code(code),
        headers.map((k, v) => CoreQuota.HeaderName(k) -> CoreQuota.HeaderValue(v)),
        HttpAnswer.Body(body)
      )
    )

  def json(body: String, headers: Map[String, String] = Map.empty, code: Int = 200): Either[String, HttpAnswer] =
    answer(code, Map("content-type" -> "application/json") ++ headers, body.getBytes("UTF-8"))

  def bytes(b: Array[Byte], mime: String): Either[String, HttpAnswer] =
    answer(200, Map("content-type" -> mime), b)

  def fixture(name: String): String = scala.io.Source.fromResource(s"media/$name")(using scala.io.Codec.UTF8).mkString

  lazy val cfg: MediaConfig =
    AppConfig
      .load(org.ekrich.config.ConfigFactory.empty)
      .media
      .copy(requestIntervalMs = MediaConfig.RequestIntervalMs(0))

  @tolerated(LintRule.G44, "pending G44 (raw value only in the newtype's companion or at a lifted boundary)")
  def polite(
      http: HttpTransport,
      c: MediaConfig = cfg,
      refusalBackoffMs: List[Polite.RefusalBackoffMs] = Nil
  ): (Polite, scala.collection.mutable.ListBuffer[Polite.IntervalMs]) =
    val slept = scala.collection.mutable.ListBuffer.empty[Polite.IntervalMs]
    var now = Polite.EpochMs(1_000_000L)
    (
      new Polite(
        http,
        c,
        ms => { slept += ms; now = Polite.EpochMs(now.value + ms.value) },
        () => now,
        refusalBackoffMs
      ),
      slept
    )

  @tolerated(LintRule.G44, "pending G44 (raw value only in the newtype's companion or at a lifted boundary)")
  def collection(
      name: Registries.MediaCollectionsKey,
      settings: String = "",
      env: Map[String, String] = Map.empty
  ): MediaCollection =
    val g = ServerPlugins.offlineWith(Nil, ConfigFactory.parseString(settings), ConfigFactory.parseMap(env.asJava))
    g.registries.mediaCollections.getOrElse(
      name,
      throw IllegalStateException(s"no media collection '$name' registered: ${g.report}")
    )

  def builtin(
      name: BuiltinMedia.EntryName,
      settings: String = "",
      env: Map[String, String] = Map.empty,
      c: MediaConfig = cfg
  ): PluginCollection =
    PluginCollection(
      BuiltinMedia.providerOf(name),
      collection(name, settings, env),
      BuiltinMedia.licencesFor(name, c)
    )
