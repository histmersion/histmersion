package com.histmersion.web.canary

final class Accent:
  def shade: Accent.Shade = Accent.Shade("#1f2433")

object Accent:
  final case class Shade(text: String)
