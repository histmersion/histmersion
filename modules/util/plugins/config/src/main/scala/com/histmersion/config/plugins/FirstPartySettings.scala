package com.histmersion
package config.plugins

import kernel.boundary.config.NewtypeConfig.given
import plugin.api.Plugin
import util.runtime.Plan

import hearth.kindlings.sconfigderivation.ConfigWriter
import org.ekrich.config.{Config, ConfigException, ConfigFactory}

final case class FirstPartySettings(plugin: Plugin.Info.Id, paths: Vector[Plan.Key]):
  def literal(path: String): Boolean =
    val full = FirstPartySettings.prefix + path
    paths.exists(declared => FirstPartySettings.covers(declared = FirstPartySettings.text(declared), changed = full)) &&
    FirstPartySettings.literalKeys.exists(key => FirstPartySettings.text(key) == full)

  def fallback(root: Config): Config =
    paths.map(FirstPartySettings.text).foldLeft(ConfigFactory.empty) { (built, path) =>
      try
        if root.hasPathOrNull(path) then
          built.withValue(path.stripPrefix(FirstPartySettings.prefix), root.getValue(path))
        else built
      catch case _: ConfigException => built
    }

object FirstPartySettings:
  def of(plugin: Plugin.Info.Id): Option[FirstPartySettings] = all.find(_.plugin == plugin)

  def keys: Vector[Plan.Key] = all.flatMap(_.paths).distinct

  def readers(changed: Plan.Key): Set[Plugin.Info.Id] =
    val path = text(changed)
    all
      .filter(_.paths.exists(declared => covers(declared = text(declared), changed = path)))
      .map(_.plugin)
      .toSet

  private def covers(declared: String, changed: String): Boolean =
    declared == changed || changed.startsWith(declared + ".")

  private def prefix = "histmersion."

  private def acquire: Vector[Plan.Key] = Vector(Plan.Key("histmersion.acquire"))

  private def literalKeys: Vector[Plan.Key] = Vector(
    Plan.Key("histmersion.acquire.core.api-key"),
    Plan.Key("histmersion.agents.providers.anthropic.api-key"),
    Plan.Key("histmersion.agents.providers.openai.api-key"),
    Plan.Key("histmersion.agents.providers.local.api-key")
  )

  private def all: Vector[FirstPartySettings] =
    Vector(
      Plugin.Info.Id("archive-org"),
      Plugin.Info.Id("oa-unpaywall"),
      Plugin.Info.Id("oa-core"),
      Plugin.Info.Id("oa-openalex"),
      Plugin.Info.Id("pmc"),
      Plugin.Info.Id("arxiv")
    ).map(FirstPartySettings(_, acquire)) ++
      Vector(
        FirstPartySettings(Plugin.Info.Id("ai-anthropic"), Vector(Plan.Key("histmersion.agents.providers.anthropic"))),
        FirstPartySettings(Plugin.Info.Id("ai-openai"), Vector(Plan.Key("histmersion.agents.providers.openai"))),
        FirstPartySettings(Plugin.Info.Id("ai-local"), Vector(Plan.Key("histmersion.agents.providers.local"))),
        FirstPartySettings(
          Plugin.Info.Id("ai-claude-code"),
          Vector(Plan.Key("histmersion.agents.providers.claude-code"))
        ),
        FirstPartySettings(Plugin.Info.Id("ai-codex"), Vector(Plan.Key("histmersion.agents.providers.codex"))),
        FirstPartySettings(Plugin.Info.Id("ai-opencode"), Vector(Plan.Key("histmersion.agents.providers.opencode")))
      ) ++
      Vector(
        FirstPartySettings(
          Plugin.Info.Id("events-gvp"),
          Vector(Plan.Key("histmersion.events.gvp"), Plan.Key("histmersion.events.min-year"))
        ),
        FirstPartySettings(
          Plugin.Info.Id("events-noaa"),
          Vector(Plan.Key("histmersion.events.noaa"), Plan.Key("histmersion.events.min-year"))
        ),
        FirstPartySettings(
          Plugin.Info.Id("events-wikidata"),
          Vector(Plan.Key("histmersion.events.wikidata"), Plan.Key("histmersion.events.min-year"))
        )
      ) ++ Vector(
        "media-wikidata",
        "media-depicts",
        "media-met",
        "media-cleveland",
        "media-aic",
        "media-loc",
        "media-pleiades",
        "media-opencontext",
        "media-smithsonian",
        "media-europeana"
      ).map(id => FirstPartySettings(Plugin.Info.Id.of(id), Vector(Plan.Key("histmersion.media")))) :+
      FirstPartySettings(
        Plugin.Info.Id("oa-landing"),
        acquire :+ Plan.Key("histmersion.plugins.oa-unpaywall.contact-email")
      )

  private def text(key: Plan.Key): String = ConfigWriter[Plan.Key].to(key).unwrapped.toString
