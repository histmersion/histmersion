package com.histmersion.domain.kernel.entity

trait IdSource:
  def next[E](): Id[E]
