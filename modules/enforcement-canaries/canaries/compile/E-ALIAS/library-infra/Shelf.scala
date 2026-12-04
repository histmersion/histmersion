package com.histmersion.domain.library.canary

import java.time.Duration as Span

final class Shelf:
  type Duration = Span
  def none(): Duration = Span.ZERO
