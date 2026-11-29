package com.histmersion
package cli

object Parsing:
  def parse(args: String*): Either[CommandLine.Outcome, Cli.Command] =
    CommandLine.parse(args) match
      case CommandLine.Outcome.Run(_, _, c, _) => Right(c)
      case other                               => Left(other)

  def parses(args: String*): Boolean = parse(args*).isRight

  def help(args: String*): String =
    CommandLine.parse(args) match
      case CommandLine.Outcome.Help(t)         => t.printed
      case CommandLine.Outcome.Failed(_, t, _) => t.printed
      case _                                   => ""
