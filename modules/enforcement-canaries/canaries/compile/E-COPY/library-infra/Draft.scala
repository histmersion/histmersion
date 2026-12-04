package com.histmersion.domain.library.canary

final case class Draft(pages: Int):
  def blank: Draft = copy(pages = 0)
