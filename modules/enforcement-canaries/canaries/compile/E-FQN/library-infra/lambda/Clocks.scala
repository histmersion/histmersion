package com.histmersion.domain.library.canary

final class Clocks:
  def zones(asked: Option[Int]): Option[Int] = asked.map(_ => java.time.ZoneOffset.UTC.getTotalSeconds)
