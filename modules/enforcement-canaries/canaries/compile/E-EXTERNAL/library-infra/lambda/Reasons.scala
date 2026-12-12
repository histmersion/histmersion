package com.histmersion.domain.library.canary

final class Reasons:
  def of(failures: List[Exception]): List[Option[String]] = failures.map(failure => Option(failure.getMessage))
