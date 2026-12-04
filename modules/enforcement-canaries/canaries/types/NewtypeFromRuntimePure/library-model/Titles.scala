package com.histmersion.domain.library.canary

final class Titles:
  def joined: Title =
    val raw = Seq("Hattusa", "Bogazkoy").mkString(" ")
    Title(raw)
