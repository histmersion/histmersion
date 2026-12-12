package com.histmersion.domain.library.canary

final case class Draft(pages: Int):
  def blanks(drafts: Option[Draft]): Option[Draft] = drafts.map(draft => draft.copy(pages = 0))
