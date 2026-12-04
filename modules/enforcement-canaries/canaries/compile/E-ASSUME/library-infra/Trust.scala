package com.histmersion.domain.library.canary

import io.github.iltotore.iron.assume

final class Trust:
  def count(value: Int): Int = value.assume
