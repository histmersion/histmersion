package com.histmersion.domain.library

import com.histmersion.domain.library.sources.Source

final case class LibraryState(sources: Map[Citekey, Source], renamed: Map[Citekey, Citekey])

object LibraryState:
  def empty: LibraryState = LibraryState(sources = Map.empty, renamed = Map.empty)
