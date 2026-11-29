package com.histmersion
package domain

object Interpolations:
  def pureNoFinding(path: String): Note = Note(s"cannot open $path")
  def pureFormattedNoFinding(n: Int): Note = Note(f"page $n%03d")
  def pureTwoSplicesNoFinding(a: String, n: Int): Citekey = Citekey(s"$a-$n")
  def valueSplicedFinding(c: Citekey): Note = Note(s"no source ${c.value}")
  def newtypeSplicedFinding(c: Citekey): Note = Note(s"no source $c")
  def mixedSplicesFinding(c: Citekey, n: Int): Note = Note(s"$n of $c")
  def refinedFinding(name: String): Shelf = Shelf.assume(s"top$name")
  def pureAssumedFinding(path: String): Note = Note.assume(s"cannot open $path")
