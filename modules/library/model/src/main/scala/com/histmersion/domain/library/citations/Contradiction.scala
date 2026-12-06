package com.histmersion.domain.library.citations

import com.histmersion.domain.kernel.time.Year
import com.histmersion.domain.library.Citekey

final case class Contradiction(cited: Cited, side: Option[Contradiction.Side])

object Contradiction:
  final case class Side(direction: Neighbor.Direction, kind: Edge.Kind, other: Cited)

  final case class Asked(about: Option[Citekey], since: Option[Year])
