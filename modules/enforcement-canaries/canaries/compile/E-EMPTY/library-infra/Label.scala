package com.histmersion.domain.library.canary

final class Label:
  def of(text: Option[String]): String = text.getOrElse("")
