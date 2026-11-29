package com.histmersion
package util.text

object Toponym:

  val Separators: Set[Char] =
    ("  \t\n\r!\"#$%&()*+,-./:;<=>?@[\\]^_{|}~" +
      "‐‑‒–—―“”„«»·…").toSet

  val Apostrophes: Set[Char] = "'`´‘’ʼʹ".toSet

  private val Aside = "\\([^)]*\\)".r

  def key(s: String): String =
    val b = new StringBuilder(s.length)
    Aside.replaceAllIn(s, " ").foreach { c =>
      if Apostrophes.contains(c) then ()
      else if Separators.contains(c) then b += ' '
      else LatinFold.foldChar(c).foreach(f => b += (if f >= 'A' && f <= 'Z' then (f + 32).toChar else f))
    }
    val spaced = b.result().replaceAll(" {2,}", " ").dropWhile(_ == ' ').reverse.dropWhile(_ == ' ').reverse
    if spaced.startsWith("the ") then spaced.drop(4) else spaced
