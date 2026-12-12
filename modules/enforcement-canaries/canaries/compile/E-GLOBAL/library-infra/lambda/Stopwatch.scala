package com.histmersion.domain.library.canary

final class Stopwatch:
  def now(asked: Option[Int]): Option[Long] = asked.map(_ => System.currentTimeMillis())
