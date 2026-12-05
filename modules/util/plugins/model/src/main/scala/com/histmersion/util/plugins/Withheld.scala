package com.histmersion.util.plugins

import com.histmersion.plugin.api.{Plugin, Registry}

final class Withheld[A] extends Registry[A]:
  def add(id: Registry.Id, contribution: A): Either[Plugin.Failure, Unit] =
    Left(Plugin.Failure.Broken(Plugin.Failure.Breakage.Ungranted))
