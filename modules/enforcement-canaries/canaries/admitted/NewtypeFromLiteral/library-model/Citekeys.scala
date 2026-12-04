package com.histmersion.domain.library.canary

final class Citekeys:
  def hattusa: Citekey = Citekey("hattusa_1990")
  def sameKeys: List[Citekey] = List(hattusa, Citekey("hattusa_1990")).distinct
