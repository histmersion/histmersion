package com.histmersion.api.kernel

trait Wording[P]:
  def sentence(problem: P): String
