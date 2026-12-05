package com.histmersion.util.settings

trait Reloader:
  def reload(): Reload.Report

object Reloader:
  def unchanged(generation: Reload.Generation, file: Page.File): Reloader = new Reloader:
    def reload(): Reload.Report =
      Reload.Report(generation, file, Reload.Changes(Vector.empty, Vector.empty), Reload.Result.Unchanged)
