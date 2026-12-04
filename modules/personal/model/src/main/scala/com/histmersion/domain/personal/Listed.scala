package com.histmersion.domain.personal

final case class Listed[A](record: A, shown: Referable.Shown)
