package com.histmersion.domain.library.canary

final class Reasons:
  def of(failure: Exception): Option[String] = Option(failure.getMessage)
