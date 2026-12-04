package com.histmersion.domain.library.canary

final class Clocks:
  def zones(): Int = java.time.ZoneOffset.UTC.getTotalSeconds
