package com.histmersion.domain.library.canary

final class Port:
  def number(configured: Option[Int]): Option[Int] = configured.map(_ => 8080)
