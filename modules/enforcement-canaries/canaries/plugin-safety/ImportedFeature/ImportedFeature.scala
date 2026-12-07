package com.histmersion.plugins.fetchers

import scala.language.experimental.captureChecking

final class ImportedFeature:
  def read: Long = java.lang.System.nanoTime()
