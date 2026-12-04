package com.histmersion.domain.library.verified.canary

final class Bounds:
  def checked(value: Int): Int =
    require(value > 0)
    value
