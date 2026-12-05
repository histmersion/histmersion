package com.histmersion.domain.library

import com.histmersion.domain.library.sources.{Body, Source}

final case class LibraryState(
    sources: Map[Citekey, Source],
    renamed: Map[Citekey, Citekey],
    bodies: Map[Citekey, Body]
)

object LibraryState:
  def empty: LibraryState = LibraryState(sources = Map.empty, renamed = Map.empty, bodies = Map.empty)
