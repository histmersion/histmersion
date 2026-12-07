package com.histmersion.util.plugins

import com.histmersion.plugin.api.{Plugin, Registry}

final class Withheld[A] extends Registry[A]:
  val scope: Plugin.Generation = new Plugin.Generation {}
  def add(id: Registry.Id, contribution: A^{scope}): Either[Plugin.Failure, Unit] =
    Left(Plugin.Failure.Broken(Plugin.Failure.Breakage.Ungranted))
