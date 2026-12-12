package com.histmersion.domain.library.canary

final class Shell:
  def sizes(commands: List[String]): List[Int] = commands.map(command => new ProcessBuilder(command).command().size())
