package com.histmersion
package plugins.aicli

import plugin.api.{Plugin, Registry, Settings}

import scala.language.experimental.captureChecking

final class OpencodePlugin extends Plugin:
  def info: Plugin.Info = ClaudeCodeRuntime.info("ai-opencode")

  def register(settings: Settings, context: Plugin.Context^): Either[Plugin.Failure, Unit] =
    OpencodeSettings
      .read(settings)
      .flatMap(read => context.aiProviders.add(Registry.Id("opencode"), OpencodeRuntime(read)))
