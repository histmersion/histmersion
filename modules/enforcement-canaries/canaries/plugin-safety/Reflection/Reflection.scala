package com.histmersion.plugins.fetchers

final class Reflection:
  def read(name: String): Class[?] = Class.forName(name)
