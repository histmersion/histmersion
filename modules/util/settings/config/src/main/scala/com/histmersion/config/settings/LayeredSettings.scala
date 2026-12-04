package com.histmersion.config.settings

import com.histmersion.domain.kernel.problem.Problems
import com.histmersion.util.settings.{Catalogue, Setting, SettingsSource}

final class LayeredSettings(layers: Layers, val catalogue: Catalogue) extends SettingsSource:
  def readings: Either[Problems, Vector[Setting.Reading]] = Right(layers.readings(catalogue))
