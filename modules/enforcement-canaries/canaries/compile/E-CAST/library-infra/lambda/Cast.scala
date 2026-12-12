package com.histmersion.domain.library.canary

final class Cast:
  def value(raw: Option[Any]): Option[String] = raw.map(value => value.asInstanceOf[String])
