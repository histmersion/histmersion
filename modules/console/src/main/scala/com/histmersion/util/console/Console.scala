package com.histmersion
package util.console

trait Console:
  def line(text: String): Unit
  def problem(text: String): Unit
  def confirm(prompt: String): Boolean =
    problem(s"$prompt Pass --yes to confirm without an interactive terminal.")
    false

object Console:
  def standard: Console = Standard

  private object Standard extends Console:
    def line(text: String): Unit = System.out.println(text)
    def problem(text: String): Unit = System.err.println(text)
    override def confirm(prompt: String): Boolean =
      Option(System.console()).exists(terminal =>
        Option(terminal.readLine("%s [y/N] ", prompt)).exists(answer =>
          answer.trim.equalsIgnoreCase("y") || answer.trim.equalsIgnoreCase("yes")
        )
      )
