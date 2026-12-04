package com.histmersion.util.settings

import com.histmersion.domain.kernel.problem.Problems

trait SettingsSource:
  def catalogue: Catalogue
  def file: Page.File
  def setup: Page.Setup
  def readings: Either[Problems, Vector[Setting.Reading]]
