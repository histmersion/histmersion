package com.histmersion.domain.library.canary

final class Shell:
  def builder(): ProcessBuilder = new ProcessBuilder("ls")
