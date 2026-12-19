package com.histmersion
package plugins.aicli

import plugin.api.{Plugin, Registry, Settings}

import scala.language.experimental.captureChecking

final class ClaudeCodePlugin extends Plugin:
  def info: Plugin.Info = ClaudeCodeRuntime.info("ai-claude-code")

  def register(settings: Settings, context: Plugin.Context^): Either[Plugin.Failure, Unit] =
    ClaudeCodeSettings
      .read(settings)
      .flatMap(read => context.aiProviders.add(Registry.Id("claude-code"), ClaudeCodeRuntime(read)))
