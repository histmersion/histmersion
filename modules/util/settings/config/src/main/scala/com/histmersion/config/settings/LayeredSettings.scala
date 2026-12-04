package com.histmersion.config.settings

import com.histmersion.domain.kernel.problem.Problems
import com.histmersion.util.settings.{Catalogue, Page, Setting, SettingsSource}

final class LayeredSettings(layers: Layers, val catalogue: Catalogue) extends SettingsSource:
  def file: Page.File = layers.file
  def setup: Page.Setup = layers.setup
  def readings: Either[Problems, Vector[Setting.Reading]] = Right(layers.readings(catalogue))
