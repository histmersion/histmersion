package com.histmersion
package plugin.api

import scala.language.experimental.safe

/** The host's log, the plugin's id on every line. A line is never shown to a person as an answer: it is for the one who
  * runs the server. Never put a credential in it.
  */
trait Log:
  def info(line: Log.Line): Unit
  def warn(line: Log.Line): Unit

object Log:
  type Line = Line.T
  object Line extends Plugin.Value[String]
