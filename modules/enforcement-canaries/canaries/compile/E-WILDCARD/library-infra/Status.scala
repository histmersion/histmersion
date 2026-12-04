package com.histmersion.domain.library.canary

enum Status:
  case Current, Contested

  def settled: Boolean = this match
    case Current => true
    case _       => false
