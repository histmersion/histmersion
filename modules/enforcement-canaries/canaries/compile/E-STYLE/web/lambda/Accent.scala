package com.histmersion.web.canary

final class Accent:
  def shades(asked: Option[Int]): Option[Accent.Shade] = asked.map(_ => Accent.Shade("#1f2433"))

object Accent:
  final case class Shade(text: String)
