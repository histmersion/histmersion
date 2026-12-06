package com.histmersion.plugin.api

trait Log:
  def info(line: Log.Line): Unit
  def warn(line: Log.Line): Unit

@scala.caps.assumeSafe
object Log:
  type Line = Line.T
  object Line extends Plugin.Value[String]
