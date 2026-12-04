package com.histmersion.util.settings

import com.histmersion.domain.kernel.problem.Problems

trait SettingsSource:
  def catalogue: Catalogue
  def readings: Either[Problems, Vector[Setting.Reading]]
