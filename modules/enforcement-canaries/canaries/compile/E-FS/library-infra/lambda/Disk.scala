package com.histmersion.domain.library.canary

import java.io.*

final class Disk:
  def exists(names: List[String]): List[Boolean] = names.map(name => new File(name).exists())
