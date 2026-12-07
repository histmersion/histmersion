package com.histmersion.plugins.fetchers

final class Cast:
  def read(value: Any): String = value.asInstanceOf[String]
