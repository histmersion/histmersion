package com.histmersion.domain.library.canary

final class Loader:
  def load(): Class[?] = Class.forName("com.histmersion.Missing")
