package com.histmersion.cli

import com.histmersion.kernel.Secret
import com.histmersion.util.console.Console

@main def histmersionCli(arguments: String*): Unit =
  val console = Console.standard
  val token = Secret(arguments.mkString(" ")).map(_.trim)
  console.line(s"hello from the capture-checked native CLI (${arguments.size.toString} arguments, ${token.toString})")
