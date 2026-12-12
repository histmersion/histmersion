package com.histmersion.domain.library.canary

final class Label:
  def of(texts: List[Option[String]]): List[String] = texts.map(text => text.getOrElse(""))
