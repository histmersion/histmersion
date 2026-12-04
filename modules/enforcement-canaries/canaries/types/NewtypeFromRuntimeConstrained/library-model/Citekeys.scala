package com.histmersion.domain.library.canary

final class Citekeys:
  def joined: Citekey =
    val raw = Seq("hattusa", "1990").mkString("_")
    Citekey(raw)
