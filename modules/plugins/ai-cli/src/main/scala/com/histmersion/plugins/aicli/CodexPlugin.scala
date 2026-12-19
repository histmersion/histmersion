package com.histmersion
package plugins.aicli

import plugin.api.{Plugin, Registry, Settings}

import scala.language.experimental.captureChecking

final class CodexPlugin extends Plugin:
  def info: Plugin.Info = ClaudeCodeRuntime.info("ai-codex")

  def register(settings: Settings, context: Plugin.Context^): Either[Plugin.Failure, Unit] =
    CodexSettings.read(settings).flatMap(read => context.aiProviders.add(Registry.Id("codex"), CodexRuntime(read)))
