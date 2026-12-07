package com.histmersion.util.settings

import scala.caps.SharedCapability

trait Reloader extends SharedCapability:
  def reload(): Reload.Report

object Reloader:
  def unchanged(generation: Reload.Generation, file: Page.File): Reloader = new Reloader:
    def reload(): Reload.Report =
      Reload.Report(generation, file, Reload.Changes(Vector.empty, Vector.empty), Reload.Result.Unchanged)
