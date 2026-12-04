package com.histmersion.domain.library.canary

final class Disk:
  def exists(): Boolean = new java.io.File("data").exists()
