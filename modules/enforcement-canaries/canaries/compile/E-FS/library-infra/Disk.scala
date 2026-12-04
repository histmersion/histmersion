package com.histmersion.domain.library.canary

import java.io.File

final class Disk:
  def exists(): Boolean = new File("data").exists()
