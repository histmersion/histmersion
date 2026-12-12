package com.histmersion.domain.library.canary

final class Loader:
  def load(names: List[String]): List[Class[?]] = names.map(name => Class.forName(name))
