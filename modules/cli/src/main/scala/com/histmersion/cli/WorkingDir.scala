package com.histmersion
package cli

object WorkingDir:

  private val Marker = "Could not determine current working directory"

  val message: String =
    "error: histmersion cannot read the directory it was started in.\n" +
      "  On macOS this is privacy protection: the folder (e.g. under ~/Documents) is off limits to this terminal.\n" +
      "  Either grant the terminal access in System Settings → Privacy & Security → Files and Folders\n" +
      "  (Documents Folder, or the folder in question), or run histmersion from another directory, e.g. `cd ~`."

  def denied(t: Throwable): Boolean =
    Iterator
      .iterate(t)(_.getCause)
      .takeWhile(_ != null)
      .take(16)
      .exists(e => Option(e.getMessage).exists(_.contains(Marker)))
