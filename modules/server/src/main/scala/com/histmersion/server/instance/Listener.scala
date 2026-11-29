package com.histmersion
package server.instance

import ox.Ox
import sttp.tapir.server.netty.sync.{NettySyncServer, NettySyncServerBinding}

import com.histmersion.config.ServerConfig
import com.histmersion.util.nonempty.NonEmptyVector
import com.histmersion.lint.{tolerated, LintRule}

final case class Listener(server: NettySyncServer, binds: NonEmptyVector[ServerConfig.Host]):

  @tolerated(LintRule.G44, "pending G44 (raw value only in the newtype's companion or at a lifted boundary)")
  def start()(using Ox): NonEmptyVector[NettySyncServerBinding] = binds.map(b => server.host(s"$b").start())
